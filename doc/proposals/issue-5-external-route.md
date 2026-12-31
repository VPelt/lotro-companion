# #5 — Upload buiten het LAN: routeontwerp (voorstel, 31 december)

Eerst de lopende Companion #2/#3/#4 afronden. Dit ontwerp ontkoppelt de netwerkkeuze van character- en serviceontwikkeling; geen netwerk-, account-, export- of productieconfigwijziging. Uiteindelijk master.

## Wat al werkt

[MQTT settings](https://github.com/VPelt/lotro-companion/blob/8db99dc66e4ec176bf0ec7482dde8a52fa670fed/src/main/java/delta/games/lotro/integration/mqtt/MqttSettings.java) hebben één broker-URI met expliciete poort (`tcp://` of `ssl://`), login, bestaand exportprofiel en interval. [MQTT transport](https://github.com/VPelt/lotro-companion/blob/8db99dc66e4ec176bf0ec7482dde8a52fa670fed/src/main/java/delta/games/lotro/integration/mqtt/MqttTransport.java) gebruikt Paho 3.1.1 en HTTPS-hostnaamverificatie voor TLS, 5s connect-timeout, begrensde backgroundretry vóór de eerste publicatie en huidige canonical ACK per logical observation. Er is dus geen reden voor een nieuwe upload-API of XML/JSON-formaat. App-level rechten en actor/topic-identity blijven hetzelfde.

[Settings dialog](https://github.com/VPelt/lotro-companion/blob/8db99dc66e4ec176bf0ec7482dde8a52fa670fed/src/main/java/delta/games/lotro/integration/mqtt/MqttSettingsDialog.java) is één bestaande Swing-dialoog; verbindingssectie boven periodiek import en status. Test connection maakt uitsluitend verbinding zonder publicatie. [Credentials](https://github.com/VPelt/lotro-companion/blob/8db99dc66e4ec176bf0ec7482dde8a52fa670fed/src/main/java/delta/games/lotro/integration/mqtt/MqttSessionCredentials.java): sessiewachtwoord exact aan broker+username gebonden, bestaande LOTRO_MQTT_PASSWORD/SCM env-file route. [ServiceRunIntent](https://github.com/VPelt/lotro-companion/blob/8db99dc66e4ec176bf0ec7482dde8a52fa670fed/src/main/java/delta/games/lotro/integration/mqtt/ServiceRunIntent.java) vergelijkt huidige persistente configuratie rondom sessie- en publicatiecontrole; een gewijzigde route moet op dezelfde manier een actieve capture stoppen.

## Werkelijke omgeving, read-only

HA Supervisor 31-12 04:00 CET: Mosquitto 7.1.3 draait, hostpoorten 1883 en 1884 gekoppeld, 8883/8884 niet gepubliceerd. TLS-certificaat/key geconfigureerd, maar moderne certificaatgeldigheid/bruikbaarheid is niet bewezen; aparte Let's Encrypt app staat op error (#357). Geen geïnstalleerde VPN-app aangetroffen in deze Supervisor-inventaris. Dat bewijst niet dat de router, andere host of Windows geen bestaande VPN heeft. Geen publiek bereikbare MQTT-route vastgesteld. Nginx Proxy Manager draait; geen bewijs van een MQTT-stream of externe routerroute. Geen DNS-/poortonderzoek buiten deze normale metadata, geen geheime waarden gelezen of opgenomen.

## Drie oplossingsroutes

| Route | Gedrag | Voordeel | Nadeel |
|---|---|---|---|
| A · Eén vaste broker via bestaande private VPN (advies als beschikbaar) | Windows VPN levert thuis-LAN/subnetroute; dezelfde URI thuis/onderweg. Normale MQTT-login en bestaand account. | **Geen Companion-code nodig** wanneer URI op beide netwerken klopt; geen publiek brokerendpoint, geen extra transport of gateway. | Bestaande werkende private route vereist, ook voor Windows serviceaccount. Router/VPN nog onbewezen. |
| B · Twee expliciete verbindingen: Thuis / Onderweg | In dezelfde dialoog lokaal en extern adres opslaan, één actieve keuze. Verre route bij voorkeur VPN; anders expliciet TLS naar de eigen broker. | Bewaart huidige lokale route, wisselen zonder URI opnieuw te typen; voorspelbaar. | Kleine settings-/GUI-aanpassing; service moet gekozen route lezen. Externe TLS/route vereist afzonderlijke infrastructuurkeuze. |
| C · Automatisch lokaal → extern | Probeer thuis en onder strikt begrensde omstandigheden alternatief vóór de eerste MQTT-send. | Weinig handmatige bediening. | Netwerkdetectie onzeker (zelfde private subnet op hotelnetwerk mogelijk); credential-/TLS-fouten mogen nooit aanleiding tot downgraden of willekeurige andere host zijn. Meer complexiteit. |

**Advies:** aantoonbaar bestaande private VPN eerst testen; dan hoogstens B voor gebruikersgemak. Niet direct een nieuwe gateway bouwen of publiek MQTT openzetten. Externe HTTPS toegang tot HA is geen bewezen MQTT-toegang. Indien geen bestaande VPN: eerst expliciet afstemmen welke private/verifieerbare route de eigenaar wil; niet ongevraagd installeren/openen. Publieke TLS is geen vervanging voor een bewuste netwerkkeuze.

## Schermontwerp: twee voorbereide iteraties

[Wireframes](external-route-wireframes.svg) ronde 1 toont A (huidige dialoog + eenvoudige bereikbaarheidstekst), B (Thuis/Onderweg keuze met beide URI's en test), C (Automatisch, met duidelijke werkelijk gekozen route). Ronde 2 verfijnt B als het opslaan van twee endpoints functioneel nodig is: één dropdown “Connection”, één actief endpointveld, ingeklapte andere route, bestaande gebruikersnaam/wachtwoord/periodieke-importvelden, test exact geselecteerde URI. VPN-variant vraagt geen vast nieuwe tweede endpoint wanneer één adres werkt. Externe status meldt het transportresultaat, niet een permanente online-status. Interface sluit aan op bestaande Engelstalige Swing dialoog. Beide schetsfasen zijn voorstellen; eigenaar heeft ze niet gekozen.

## Kleinste implementatie bij B, als eigenaar dat kiest

- Bestaande `broker` blijft de backwards-compatible lokale route, nieuwe optionele remote URI en expliciete routekeuze; geen tweede configbestand, geen migratie van oude waarden. Legacy/default Home. Geen nieuwe endpoint op basis van private IP-heuristiek.
- Eén bestaand account en één bestaand credentialpad alleen indien eigenaar bevestigt dat beide URI's dezelfde broker/account vertegenwoordigen. GUI kandidaatwachtwoord blijft exact scoped; environment secret geldt uitsluitend voor de bewust opgeslagen geselecteerde verbinding, nooit een ongevraagd ontdekt adres. Geen inlogwaarden opslaan in properties. Externe TLS-route gebruikt valide vertrouwde certificaten plus hostnaamcontrole; geen trust-all of hostname-disable. Private VPN-route kan hetzelfde bestaande tcp-adres gebruiken als vertrouwd LAN binnen de tunnel, buiten tunnel niet als fallback.
- `MqttSettings.sameConfiguration` neemt effectieve keuze/adressen op; `ServiceRunIntent` stopt oude capture zodra settings veranderen. GUI handmatige route en SCM gebruiken één transport, één start-/stopworkflow, dezelfde exports en identity checks. Bestaande retries en ACK's ongewijzigd; geen volledige batch herpubliceren bij gedeeltelijke upload. Test connection verstuurt geen characterdata, test van iedere route is een bewuste knopactie; geen verborgen route probe.
- Geen extra achtergrondproces, topics, source rights of app scopes. Laatste bevestigde data blijft behouden bij offline verbinding.

## Acceptatie bij latere realisatie

Thuis oude configuratie ongewijzigd; remote werkelijk vanaf ander netwerk met gecontroleerde brokeridentiteit; GUI én service gebruiken gekozen route; cert-/authfout duidelijk en geen downgrade; wissel stopt vorige actieve capture; login niet dubbel opgeslagen of zichtbaar in logs; geen import wanneer geen actieve character; geen extra file-format wijziging. Genuine ontvangst en juiste character/ACK volgens bestaand profiel. Eigenaar moet nog kiezen of bestaande VPN volstaat en of twee profielen nodig zijn; geen vervolginstallatie totdat lopende #2/#3/#4 en gekozen route afgerond zijn.

