# Cumulatieve bronkandidaat #2/#3/#4

Bronbasis: Windows-service `44b0df64d2a407f717288fbfea3c684a7dcec874`; native evidence-kandidaat `72e5c13e919e43b857f18cecf560c7565a1a7380`; gezamenlijk vertrekpunt `04175b62613ae19f19f82e6ed93c2f0e6b725f73`. Eén cumulatieve bronbranch, niet geïnstalleerd of gemerged in master.

## Werkelijke integratie

- Alle 26 in de #2/#3-vergelijking gewijzigde paden opgenomen; 25 verschillen tegen #4, één identiek. ClientImportRunner behoudt letterlijk de eerdere #4-bron: normale GUI-import en headless één proces gebruiken dezelfde importlease, bestaande native diagnosticacallback en cleanup.
- NativeImportEvidence en test volgen #2/#3 met de unieke same-worker IN_PROGRESS→DONE-eis. Geen afleiding van operationele data uit XML, statustijd of DONE alleen. De daadwerkelijke native observerpatch (5.30) en onafhankelijke capture/attempt/account-link blijven nodig; het is geen runtime activering.
- CanonicalProfile behoudt referentie/equality van de #4 instellingencheck en vergelijkt ook de nieuwe opt-in objectiveEvidenceGroups en paginabudget. Standaard objective-evidence blijft uit; het Companion-bestandsformaat blijft ongewijzigd.
- MqttTransport behoudt de oorspronkelijke GUI-overloads, achtergrond-overload, connect retry, validatie, ACK, en afbreekguard; gewone berichten zijn een logisch één-pakketbericht, multipart wacht één applicatie-ACK en gebruikt dezelfde stillCurrent guard vóór ieder pakket. Geen nieuw brokerroute of service privilege.
- De #4 service build gebruikt RunFromSource.java --release 8 op alle hoofdbronnen. De #2/#3-bron introduceerde zeven records, pattern instanceof, var, Java9 collectiefactories, String.isBlank en Stream.toList; een blinde merge breekt die build. Vervangen door Java8-equivalente immutable final valueclasses (zelfde constructors, validations, accessors en value equals/hashCode), casts, expliciete types en collections. Dit wijzigt geen bewijsregels. Ook betreffende selftests aangepast aan Java8.
- Windows service lifecycle, instellingenroute, installatie, native identity checks, cross-process lease en 15 minuten gedrag blijven #4.

## Acceptatie en beperking

26/26 exacte bestandsreadbacks tegen samengestelde inhoud. Git-vergelijking tegen #4 bevestigt precies 25 gewijzigde paden, geen overige wijzigingen. Gerichte statische controle op de hierboven genoemde nieuwere Java-constructies en routing behouden. Geen javac/build, Java selftest, native decoderinstallatie, MQTT of SCM uitgevoerd. Geen productieclaim. Eerst echte owner-build (bestaande --build-service route en lokale Paho), bestaande #4 scenario's, #2/#3 selftests en native source witness; pas daarna normale bestaande GUI en werkelijke SCM-acceptatie. De cumulatieve branch vervangt de losse kandidaten als integratievertrekpunt; niet blind over bestaande checkout schrijven.
