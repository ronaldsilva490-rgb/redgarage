# RED Garage

Painel Android do RED Garage para Honda Fan 160 2025 com central
Athlon M250-X (id 76551). App nativo em Java, sem Gradle: painel em
paisagem com velocidade GPS, RPM, TPS, injeção, avanço, bateria,
temperaturas, gravação de percursos e atualização OTA.

- **Pacote:** `top.redsystems.garage`
- **Versão atual:** 0.67.27 (versionCode 96), minSdk 31, targetSdk 34
- **Ponte:** conecta por Bluetooth LE ao `ATHLON_76551` e sincroniza
  percursos e sessões GPS com o portal na VM (`https://redsystems.top/athlon/`)

## Estrutura

| Pasta/arquivo | O que é |
|---|---|
| `AndroidManifest.xml` | Manifesto do app (pacote, versão, permissões) |
| `build_apk.py` | Script de build: javac 17 → d8 → aapt2 → zipalign → apksigner |
| `src/top/redsystems/speedometer/` | `MainActivity.java` (painel, UI em Canvas), `RideTrackerService.java`, `GpsRideStore.java`, `RpmPalette.java` |
| `src/top/redsystems/garage/` | `BridgeService.java` (BLE), `Protocol.java`, `OtaUpdater.java`, `OtaReceiver.java`, `OtaJobService.java`, `OtaApkProvider.java`, `RideStore.java`, `RideSync.java`, `Registry.java`, `Vault.java`, `ProvisionReceiver.java` |
| `res/` | Recursos: `drawable/`, `drawable-nodpi/`, `font/` (16 fontes OFL), `raw/`, `xml/` |
| `modules/` | Paletas de RPM (`rpm-palette-r1..r9.json`) e `publish-modules.ps1` |
| `ota/` | `publish-ota.ps1` — publica o APK e o manifesto OTA |
| `deploy/` | `server.py` — cópia de referência do relay (ver aviso abaixo) |
| `build/` | `provision_phone.py` — provisionamento do celular |
| `design-reference/` | Referência visual: tokens, SVGs, mockups |
| `licenses/` | Licenças OFL das fontes |
| `docs/` | `runbook.md` (guia completo de build/manutenção) e `build-deploy-codex.md` (comandos literais extraídos do Codex) |

## Como compilar

**O build só roda na VM Oracle** (`redsystems.top`). No PC não há JDK
nem Android SDK. Resumo do fluxo:

1. Edite a fonte aqui (a UI é quase toda Canvas em `MainActivity.java`).
2. Suba a versão manualmente no `AndroidManifest.xml` (`versionCode` e
   `versionName` — o `build_apk.py` não incrementa sozinho).
3. Envie os arquivos alterados para a VM com `scp` para
   `~/red-speedometer-build-20261108/`.
4. Na VM: `python3 build_apk.py` (leva ~45–60 s; confirme com `ls -l out/`).
5. Traga o APK de volta com `scp` e instale no Poco com `adb install -r`,
   ou publique via OTA com `ota/publish-ota.ps1`.

Passo a passo completo, com os comandos literais, em
[docs/runbook.md](docs/runbook.md).

## Assinatura

O APK é assinado na VM com o keystore `~/athlon-android-build/signing/bridge.p12`.
A chave de assinatura e o arquivo de senha **nunca** entram neste
repositório (ver `.gitignore`).

## Avisos

- `deploy/server.py` é uma cópia de referência do relay: ele importa os
  módulos `protocol`, `control`, `rides` e `gps_rides`, que vivem no portal
  da VM (`~/athlon-client`) e não estão neste repo. Sozinho, ele não roda.
- Não confunda a `MainActivity.java` avulsa que pode existir na raiz da VM
  (antiga, não compilada) com a de `src/top/redsystems/speedometer/`.
- A velocidade GPS vem de `Location.getSpeed()` do Android, convertida com
  `× 3,6`, e as sessões GPS não gravam nem enviam coordenadas — só horário,
  duração, distância, velocidade e precisão.

## Histórico

Ver [CHANGELOG.md](CHANGELOG.md).
