#!/usr/bin/env python3
"""Isolated optional B3 integration test. Requires amqtt 0.11.3 / paho-mqtt 2.1 and
the separately supplied canonical writer source directory; no live broker or user data."""
import argparse
import copy
import asyncio
import json
import os
from pathlib import Path
import socket
import subprocess
import sys
import tempfile
import multiprocessing
import time
from amqtt.broker import Broker

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--writer", required=True, type=Path)
    parser.add_argument("--java-classpath", required=True)
    parser.add_argument("--interval", action="store_true")
    args = parser.parse_args()
    writer = args.writer.resolve()
    sys.path.insert(0,str(writer))
    from lotro_writer.transport import BrokerConfig, MQTTConnection, MQTTStore, Scope, CanonicalWriter
    from lotro_writer.service import parse_config
    from lotro_writer.domain import validate_envelope, merge
    with socket.socket() as sock:
        sock.bind(("127.0.0.1",0))
        port=sock.getsockname()[1]
    started=multiprocessing.Event()
    broker_process=multiprocessing.Process(target=run_broker,args=(port,started),daemon=True)
    broker_process.start()
    assert started.wait(10),"isolated broker did not start"
    env=os.environ.copy(); env["PYTHONPATH"]=str(writer)
    java=["java","-cp",args.java_classpath,"delta.games.lotro.integration.mqtt.CanonicalObservationSelfTest"]
    process=None
    try:
        with tempfile.TemporaryDirectory(prefix="companion-b2-test-") as directory:
            tmp=Path(directory); output=tmp/"observations"
            subprocess.run(java+[str(output)],check=True,timeout=60)
            messages=[json.loads(path.read_text()) for path in sorted(output.glob("observation-*.json"))]
            scope_config={}
            for msg in messages:
                types={r["reference"]["type"] for r in msg["payload"]["data"]}
                validate_envelope(msg["payload"],"character",msg["subjectId"],types)
                scope_config[(msg["subjectId"],msg["dataset"])]=dict(kind="progress",subjectId=msg["subjectId"],
                    dataset=msg["dataset"],types=sorted(types),producers=["synthetic-companion"],manual_producers=[])
            config={"broker":{"host":"127.0.0.1","port":port,"io_timeout":4,"grace_seconds":60},
                    "datasets":list(scope_config.values())}
            cfg_path=tmp/"config.json"; cfg_path.write_text(json.dumps(config))
            entry=[sys.executable,"-m","lotro_writer","--config",str(cfg_path)]
            subprocess.run(entry+["--initialize-isolated"],env=env,check=True,timeout=120)
            process=subprocess.Popen(entry,env=env)
            cfg,datasets,identity=parse_config(config)
            # Check live readiness using exact retained health topic, then invoke real Java sender.
            connection=MQTTConnection(cfg)
            try:
                store=MQTTStore(cfg,connection)
                deadline=time.monotonic()+90
                while time.monotonic()<deadline:
                    try:
                        health=json.loads(store.read("lotro/status/"+identity))
                        if health["readiness"]=="ready": break
                    except Exception: pass
                    time.sleep(.25)
                else: raise AssertionError("B3 writer readiness not achieved")
            finally: connection.close()
            subprocess.run(java+[str(output),str(port)]+(["interval"] if args.interval else []),check=True,timeout=240)
            # Stop the writer before readback: avoids aMQTT simultaneous
            # clean-session subscription teardown race (not production evidence).
            process.terminate(); process.wait(40); process=None
            time.sleep(.5)
            connection=MQTTConnection(cfg)
            try:
                reader=CanonicalWriter(MQTTStore(cfg,connection),datasets,identity)
                reader.hydrate()
                if args.interval:
                    iv=json.loads((output/"interval.json").read_text())
                    validate_envelope(iv["payload"],"character",iv["subjectId"],{"virtue"})
                    # Same real Java v3 record: prove writer ordering against earlier and
                    # overlapping precise manual evidence, not an invented point timestamp.
                    live=iv["payload"]["data"][0]
                    manual=copy.deepcopy(live)
                    for key in ("observationDate","observationTimeZone","observationNotBefore","observationNotAfter"):
                        manual.pop(key,None)
                    manual["source"]={"kind":"manual","recordId":"synthetic-manual"}
                    manual["value"]=5
                    manual["observedAt"]="2026-03-01T09:59:59Z"
                    assert merge([manual],[live]).records[0]["value"]==live["value"], "later verified interval must win"
                    manual["observedAt"]="2026-03-01T10:00:06Z"
                    conflict=merge([manual],[live])
                    assert conflict.records[0]["value"]==5 and conflict.conflicts, "overlap cannot supersede manual"
                    print("B3 v3 reducer: actual Java evidence interval wins only if strictly later; overlap preserves manual")
                for msg in messages:
                    s=Scope("progress",msg["subjectId"],msg["dataset"])
                    state=reader.state[s]
                    facts=state.records
                    assert len(facts)==len(msg["payload"]["data"]), "replay created extra facts"
                    assert all(r["subjectId"]==msg["subjectId"] for r in facts)
                    assert any(r["value"]==0 and type(r["value"]) is int for r in facts) if msg["dataset"]=="virtues" else True
                print(f"B3 retained readback: {len(messages)} scoped observations, two characters, replay without duplicate facts")
            finally: connection.close()
    finally:
        if process:
            process.terminate()
            try: process.wait(40)
            except subprocess.TimeoutExpired: process.kill(); process.wait()
        # Broker is disposable and loopback-only; kill its own process rather than
        # wait on aMQTT clean-session shutdown (known pending-session race).
        broker_process.terminate(); broker_process.join(15)
        if broker_process.is_alive(): broker_process.kill(); broker_process.join(15)

def run_broker(port,started):
    async def serve():
        broker=Broker({"listeners":{"default":{"type":"tcp","bind":f"127.0.0.1:{port}"}},
                       "plugins":{"amqtt.plugins.authentication.AnonymousAuthPlugin":{"allow_anonymous": True}}})
        await broker.start()
        started.set()
        await asyncio.Future()
    asyncio.run(serve())

if __name__=="__main__": main()
