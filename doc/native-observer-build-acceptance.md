# Native observer: gecompileerde bronvariant (#2/#3)

De normale cumulatieve branch blijft werken tegen de oorspronkelijke extractor 5.30 zonder wijzigingen in afhankelijkheden. Deze **aparte bronvariant** voegt de publieke observer aan de bestaande extractor én de gewone `ClientImportRunner` toe. Er is geen nieuwe GUI, instelling, proces, game-read, exportbestand of MQTT-route.

## Volledige bronbuild

- Exact upstream tag 5.30: `9a5a462ae78451b631fda4365e53d12746c2fa67`. Bestaande `lotro-data-extractor-5.30-normal-decoded-observer.patch` toegepast.
- Alle 59 upstream Java-hoofdbronnen gecompileerd met ECJ 3.38.0, Java 8 source/target en de echte Java 8 rt/jce/jsse API uit de normale officiële Companion-distributie. De oorspronkelijke extractor JAR is uit het classpath gelaten. Exact bestaande Core 24.12, Dat Utils 11.13 en overige normale JARs. Exit 0; 64 classfiles, allemaal major 52, geen waarschuwingen.
- Nieuwe `companion-normal-import-observer-5.30.patch` toegepast op cumulatieve Companion commit `34e81c6109072da0e295573975bd4b0f637ec269`. Alle 849 hoofdbronnen gecompileerd tegen de daadwerkelijk herbouwde volledige extractor (geen oorspronkelijke extractor JAR of class shadowing). Exit 0; 1693 classfiles, allemaal major 52; 27 bestaande gewone waarschuwingen. De bestaande NativeImportEvidenceSelfTest is tegen deze build geslaagd. Geen Windows/game/MQTT-capture uitgevoerd.

## Werking en grenzen

De scope zit rond de bestaande gewone extractie, ook voor de Windows-service. De oorspronkelijke statuscallback kiest uitsluitend één werkelijk actieve groep. Verkeerde callbackthread, ontbrekende groep, ambiguïteit of onvoltooide import levert geen bruikbaar bewijs. De scope geeft een onveranderlijke lijst terug met alle gebeurtenissen, inclusief unresolved duplicate witnesses. De lijst wordt alleen aan het resultaat toegevoegd voor bevestigde IN_PROGRESS→DONE groepen, succesvolle terminale import en de bestaande exacte identiteit uit verse summary. Deze gegevens zijn nog steeds ruwe diagnostiek, geen operationele voorraad of quest-teller.

VaultDescriptor 11.13 biedt in de concrete klasse alleen capaciteit/hoeveelheid/chest-methodes; de individuele VaultItemDescriptor biedt een owner IID. Dat is geen zelfstandige eigenaar- of accountbinding. Daarom mag een eigenaar of shared-bank-account nog niet worden afgeleid uit de rijen. Quest/deed-attempt en decoder-aanwezigheid blijven onbekend totdat onafhankelijk bewezen. Geen volledige/lege voorraad of actuele totalen op grond van deze scope. De gewone XML-export en MQTT-overdracht zijn ongewijzigd.

## Volgende echte acceptatie op Voyager

1. Bestaande cumulatieve branch pullen in VS Code; voor deze aparte variant legitieme gepatchte extractorbron volledig bouwen tegen dezelfde bibliotheken en die dependency gebruiken (niet naast de originele JAR), daarna de callerpatch toepassen. De normale stock-JAR branch vereist dit niet.
2. Eén gewone import van het ingelogde character verifiëren. De bestaande publieke callbacks moeten op dezelfde importworker exact de actieve groep en correcte echte native identiteit leveren. Controleer vervolgens de werkelijk verkregen observaties vóór activering van de al bestaande D4b/D3a transportgates. Bij ontbrekend bewijs blijven deze velden onbekend.
3. Pas na bewezen container-/identiteitsbinding de ruwe observaties converteren naar de bestaande MQTT-typed route en een gewone ACK verifiëren; bronbestandsformaat blijft gelijk. De Windows-service installatie/SCM-acceptatie gebruikt de eerder beschreven normale servicebuild en blijft een apart werkelijk Windows-acceptatiemoment.

Geen productie-release, installer, master-merge, CI of installatie. Dit is een geteste bronvariant, niet de bewering dat het huidige spel de callbacks in werkelijkheid heeft aangeroepen.
