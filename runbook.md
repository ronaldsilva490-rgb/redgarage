# RED Garage — Runbook de build e manutenção

> **Data:** 2026-12-10. Investigação somente-leitura na VM Oracle (`redsystems.top`) e no PC Windows (`red-pc`, via Tailscale + SSH).
> **Fontes:** inspeção direta dos arquivos + extração das sessões do Codex no PC. Detalhe completo dos comandos extraídos do Codex em `~/workspace/red-garage-build-deploy-codex.md`.
> **App:** RED Garage, pacote `top.redsystems.garage`, painel Android em Java para Honda Fan 160 2025 + central Athlon M250-X (id 76551).
> **Regra de ouro: o build SÓ roda na VM.** No PC não há JDK nem Android SDK.

---

## 1. Layout dos repositórios — PC vs VM

### 1.1 Fonte canônica: o PC

| Item | Valor |
|---|---|
| **Fonte canônica** | `C:\Users\ronal\Documents\Codex\2026-10-31\oi\red-speedometer` |
| Pacote | `top.redsystems.garage` |
| Versão | **0.67.27, versionCode 96**, minSdk 31, targetSdk 34 |
| Última edição | 12/11/2026 10:00 (`AndroidManifest.xml` e `MainActivity.java` 09:58) |
| Arquivos .java | 15 (11 em `src/top/redsystems/garage/`, 4 em `src/top/redsystems/speedometer/`) |
| `MainActivity.java` | 80.592 bytes, 12/11/2026 09:58 |
| `out/RED-Garage.apk` | 2.190.208 bytes, 12/11/2026 10:04, SHA-256 `8080b22a6d0ce7e36d07cc1558b5a86b49db54eec79e1b7e49a45d634b32f0fe` |

Estrutura do topo: `AndroidManifest.xml`, `build_apk.py`, `README.md` (desatualizado — fala em "protótipo 0.16"), `src/`, `res/` (32 arquivos: `drawable/`, `drawable-nodpi/`, `font/`, `raw/`, `xml/`), `out/`, `modules/` (`index.json` + `rpm-palette-r1..r9.json` + `publish-modules.ps1`), `ota/` (`publish-ota.ps1`), `deploy/` (`server.py`), `build/` (`provision_phone.py`), `design-reference/` (`tokens.json`, SVGs), `licenses/`, `red-garage-mark.svg`.

### 1.2 O que há na VM (NÃO é a fonte canônica — está defasada)

| Caminho na VM | Conteúdo |
|---|---|
| `~/red-speedometer-build-20261108` | Fonte **0.67.2, versionCode 71**, pacote **antigo** `top.redsystems.athlonbridge`, 09/11/2026. É só um espelho de build: a fonte é enviada do PC por `scp` a cada build. **Não edite aqui como fonte.** |
| `~/red-speedometer-build-20261108-base` | Fonte **0.66, versionCode 68**, mesmo pacote antigo. Cópia-base preservada. Difere da 0.67.2 só no manifest, em `MainActivity.java` (versão/crédito na engrenagem + 6 fontes/estilos novos) e em `OtaUpdater.java` (fechamento do fluxo antes do commit). |
| `~/android-bridge` | **Ponte 0.12, versionCode 12** — app separado, anterior à integração (só ponte BLE, sem GPS, sem OTA, sem pacote `speedometer`). |
| `~/athlon-android-build` | SDK + assinatura (ver §2). |
| `~/athlon-client` | Portal web (ver §9). Na VM é a cópia viva (recebeu a correção GPS-speed em 08/12/2026). |
| `~/athlon-setup-sdk.py` | Script que baixa o SDK do Google (ver §2). |

### 1.3 Outras cópias no PC

- `C:\Users\ronal\Documents\Codex\2026-10-31\oi\android-bridge\AndroidManifest.xml` — Ponte 0.12 (app separado).
- `...\oi\red-speedometer\out\ota-base-source\` — snapshot da base 0.66 (code 68) guardado dentro da pasta da 0.67.27.
- `...\oi\work\athlon-apk\` + `athlon.apk` — APK original da Athlon (10 MB), só referência.
- `C:\Users\ronal\Desktop\red-garage-design\` — referência visual do design (`tokens.json`, `README.md`, `reference/landscape.html`, `assets/gauge.svg`).
- **Atenção:** a versão **0.67.24 / versionCode 93 não existe em lugar nenhum** (nem PC, nem VM). A progressão real em 12/11 foi 0.67.24 → 0.67.25 (94) → 0.67.26 (95) → 0.67.27 (96) — os números 24/25/26 foram versões intermediárias do dia, e a fonte final no PC já é a 0.67.27.

---

## 2. Toolchain (tudo na VM)

| Ferramenta | Caminho | Versão medida |
|---|---|---|
| JDK | `/usr/bin/java`, `/usr/bin/javac` | OpenJDK **17.0.21.1** (`javac 17.0.21.1`) |
| Android SDK platform | `~/athlon-android-build/sdk/android-34/android.jar` | Platform 14, API 34, ext 7 r03 |
| Build-tools | `~/athlon-android-build/sdk/android-15/` | **35.0.0** (`aapt`, `aapt2`, `d8`, `apksigner`, `zipalign`, `dexdump`) |
| `aapt` | `.../android-15/aapt` | v0.2-11948202 |
| `aapt2` | `.../android-15/aapt2` | 2.19-11948202 |
| `d8` | `.../android-15/d8` | D8 8.6.2-dev (R8) |
| `apksigner` | `.../android-15/apksigner` | 0.9 |
| `zipalign` | `.../android-15/zipalign` | sem flag `--version` (só existe e funciona) |
| `keytool` | `/usr/bin/keytool` | OpenJDK 17 |

- **Não há Gradle** (`gradlew`/`build.gradle` inexistentes), **não há `.sh`** na home da VM, **não há Android Studio**.
- `JAVA_HOME`, `ANDROID_HOME`, `ANDROID_SDK_ROOT` estão **vazios** na VM — os scripts usam caminhos literais `~/athlon-android-build/sdk/...`.
- `~/athlon-setup-sdk.py` (idêntico a `~/android-bridge/build/setup_sdk.py`): baixa do `https://dl.google.com/android/repository/` só `platforms;android-34` e `build-tools;35.0.0`, confere SHA-1, extrai e grava `sdk/SDK_LICENSE.txt`.
- **No PC não há toolchain:** sem `java`/`javac`, sem Android SDK, `C:\Users\ronal\athlon-android-build` **não existe**, sem `ANDROID_HOME`/`JAVA_HOME`. Rodar `python build_apk.py` no PC falha com `FileNotFoundError` (WinError 2). `adb` existe no PC só via scrcpy (`C:\Users\ronal\AppData\Local\Microsoft\WinGet\Packages\Genymobile.scrcpy_...\scrcpy-win64-v5.0.1\adb.exe`, ADB 1.0.41 v37.0.1).

### 2.1 Assinatura (só caminhos — nunca copie valores)

- Keystore: `~/athlon-android-build/signing/bridge.p12` (PKCS#12, alias `bridge`, RSA 3072, `CN=Red Systems Athlon Bridge`, modo 600).
- Senha: arquivo `~/athlon-android-build/signing/password` (54 bytes, modo 600). Os scripts usam `--ks-pass file:<caminho>/password`.
- **Nenhum `.jks`/`.keystore` existe.** `build_remote.py` (Ponte) cria a chave com `keytool -genkeypair` se ela não existir.
- Verificação: `apksigner verify --verbose` retorna `Verified using v3 scheme: true`, 1 signer (v1/v2/v3.1/v4: false nos APKs verificados).

---

## 3. Passo a passo EXATO de compilar

### 3.1 Ciclo canônico (repetido 29 vezes na sessão 09/11 — comandos literais, PowerShell no PC)

Pré-requisito: sessão PowerShell no PC, cwd `C:\Users\ronal\Documents\Codex\2026-10-31\oi`. Chave SSH: `C:\Users\ronal\.ssh\oracle_vm`.

**Passo 1 — Bump manual de versão no PC** (o `build_apk.py` NÃO incrementa versão):

```powershell
(Get-Content red-speedometer/AndroidManifest.xml -Raw).Replace('versionCode="96" android:versionName="0.67.27"','versionCode="97" android:versionName="0.67.28"') | Set-Content -NoNewline red-speedometer/AndroidManifest.xml
```

(Exemplo com 96→97; ajuste os números. Nas sessões também foi usado `tools.apply_patch` no manifest com o mesmo efeito.)

**Passo 2 — Enviar a fonte alterada para a VM e compilar lá:**

```powershell
$key='C:\Users\ronal\.ssh\oracle_vm'; scp -i $key 'red-speedometer/src/top/redsystems/speedometer/MainActivity.java' ubuntu@redsystems.top:/home/ubuntu/red-speedometer-build-20261108/src/top/redsystems/speedometer/MainActivity.java; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; scp -i $key 'red-speedometer/AndroidManifest.xml' ubuntu@redsystems.top:/home/ubuntu/red-speedometer-build-20261108/AndroidManifest.xml; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; ssh -i $key ubuntu@redsystems.top 'cd /home/ubuntu/red-speedometer-build-20261108 && python3 build_apk.py'
```

Envie **todos** os arquivos alterados (ex.: outros `.java`, `res/font/*`, `res/drawable/*`, `res/raw/*`) com `scp` para o caminho equivalente em `~/red-speedometer-build-20261108/`. O build leva ~45–60 s.

> ⚠️ O executor do Codex retornava após ~10 s com saída vazia enquanto o build continuava na VM. **Não é erro.** Confirme o fim do build assim:
>
> ```powershell
> ssh -i $key ubuntu@redsystems.top "ps -eo pid,etime,cmd | grep -E 'build_apk|javac|aapt2' | grep -v grep; ls -l --time-style=long-iso /home/ubuntu/red-speedometer-build-20261108/out/RED-Garage.apk"
> ```
>
> Ou aguarde ativamente: `ssh ... "while pgrep -f '^python3 build_apk.py$' >/dev/null; do sleep 2; done; ls -l .../out/RED-Garage.apk; ~/athlon-android-build/sdk/android-15/apksigner verify --verbose .../out/RED-Garage.apk"`.

**Passo 3 — Trazer o APK de volta e instalar no celular (Poco via adb Wi-Fi):**

```powershell
$key='C:\Users\ronal\.ssh\oracle_vm'; scp -i $key ubuntu@redsystems.top:/home/ubuntu/red-speedometer-build-20261108/out/RED-Garage.apk red-speedometer/out/RED-Garage.apk; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; adb devices; adb install -r red-speedometer/out/RED-Garage.apk; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; adb shell dumpsys package top.redsystems.garage | Select-String 'versionName|versionCode'
```

Resultado esperado: `Performing Streamed Install / Success / versionCode=97 ... / versionName=0.67.28`. (Nas sessões antigas o pacote era `top.redsystems.athlonbridge`; hoje é `top.redsystems.garage`.)

**Passo 4 — Verificação visual (opcional, padrão nas sessões):**

```powershell
adb shell am force-stop top.redsystems.garage; adb shell monkey -p top.redsystems.garage 1; Start-Sleep -Milliseconds 650; adb shell screencap -p /sdcard/garage-start.png; adb pull /sdcard/garage-start.png red-speedometer/out/garage-start.png
```

### 3.2 O que o `build_apk.py` faz na VM (conteúdo literal, `~/red-speedometer-build-20261108/build_apk.py`)

```python
root = <dir do script>; work = ~/"athlon-android-build"; sdk = work/"sdk"
android = sdk/"android-34"/"android.jar"; tools = sdk/"android-15"
out = root/"out"; classes = out/"classes"; dex = out/"dex"
```

1. Cria `out/`; apaga e recria `out/classes` e `out/dex`.
2. `javac -encoding UTF-8 -source 17 -target 17 -classpath <android.jar> -d out/classes <todos os src/**/*.java ordenados>` — **só `src/`**.
3. `d8 --lib <android.jar> --min-api 31 --output out/dex out/classes/**/*.class` → `out/dex/classes.dex`.
4. `aapt2 compile --dir <root>/res -o out/resources.zip`.
5. `aapt2 link -o out/unsigned.apk -I <android.jar> --manifest <root>/AndroidManifest.xml out/resources.zip`.
6. Anexa `dex/classes.dex` como `classes.dex` dentro de `unsigned.apk` (zipfile, `ZIP_DEFLATED`).
7. `zipalign -f 4 out/unsigned.apk out/aligned.apk`.
8. `apksigner sign --ks <work>/signing/bridge.p12 --ks-pass file:<work>/signing/password --out out/RED-Garage.apk out/aligned.apk`.
9. `apksigner verify --verbose out/RED-Garage.apk`; imprime `APK: <root>/out/RED-Garage.apk`.

### 3.3 Variante de staging para módulos (sessão 12/11)

Para mudanças de módulos/recursos, as sessões usaram um staging limpo em `/tmp/garage-modules-stage` em vez do diretório de build principal (exemplo literal, turno 1 de 12/11):

```powershell
$key=Join-Path $env:USERPROFILE '.ssh\oracle_vm'; ssh -i $key ubuntu@redsystems.top "mkdir -p /tmp/garage-modules-stage/res/raw /tmp/garage-modules-stage/res/drawable"; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; scp -i $key AndroidManifest.xml ubuntu@redsystems.top:/tmp/garage-modules-stage/AndroidManifest.xml; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; scp -i $key src/top/redsystems/speedometer/MainActivity.java ubuntu@redsystems.top:/tmp/garage-modules-stage/src/top/redsystems/speedometer/MainActivity.java; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; scp -i $key res/raw/power_settings_new.svg ubuntu@redsystems.top:/tmp/garage-modules-stage/res/raw/power_settings_new.svg; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; scp -i $key res/drawable/power_settings_new.xml ubuntu@redsystems.top:/tmp/garage-modules-stage/res/drawable/power_settings_new.xml; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; ssh -i $key ubuntu@redsystems.top "cd /tmp/garage-modules-stage && python3 build_apk.py"
```

Depois: `scp` do APK de volta e `./ota/publish-ota.ps1 -ReleaseNotes '...'`. Note que o staging precisa conter `build_apk.py` e a árvore mínima (`src/`, `res/`, manifest) — na sessão, o staging já existia de deploys anteriores.

---

## 4. Como subir versionCode/versionName

- Edite **só** a primeira linha de `AndroidManifest.xml` no PC:
  `<manifest ... package="top.redsystems.garage" android:versionCode="96" android:versionName="0.67.27">`.
- O `build_apk.py` **não** incrementa versão — todo bump é manual (PowerShell `.Replace` ou `apply_patch`).
- `MainActivity.java` lê o `versionName` em runtime via `PackageManager` e exibe `VERSÃO <nome>` no popup de Ajustes — não há versão fixada no código.
- **OTA só detecta atualização se `versionCode` for maior que o instalado.** Cuidado com a base 0.66 (code 68): na sessão 09/11 a 0.67 final precisou ir para code 69 para ficar acima da base 0.66 (code 68) e o OTA detectar.
- Manifesto atual (0.67.27): `minSdkVersion="31"`, `targetSdkVersion="34"`, label `RED Garage`, ícone `@drawable/red_garage`, tema `Theme.Material.NoActionBar`, `usesCleartextTraffic="false"`, `allowBackup="false"`. Permissões: localização fina/grossa, internet, rede, boot, wake lock, vibrate, `BLUETOOTH_SCAN` (`neverForLocation`), `BLUETOOTH_CONNECT`, notificações, foreground service (connectedDevice + location), `REQUEST_INSTALL_PACKAGES`, `UPDATE_PACKAGES_WITHOUT_USER_ACTION`. Features: `bluetooth_le` e `location.gps` (`required=true`).

---

## 5. Como devolver o APK pro PC e instalar no celular

- **Celular de teste:** Poco, modelo `22111317PG` (`moonstone_p_global`), via `adb` Wi-Fi. IPs vistos: `192.168.1.115:5555` (08/11), `192.168.1.115:42049` (09/11), `192.168.1.113:39329` (12/11). Conectar: `adb connect <ip>:<porta>`; conferir com `adb devices -l`.
- **Instalação direta:** `adb install -r red-speedometer/out/RED-Garage.apk` e conferir com `adb shell dumpsys package top.redsystems.garage | Select-String 'versionName|versionCode'`.
- **Via OTA (sem cabo/adb):** ver §8.

---

## 6. Como editar UI vs lógica (quais arquivos)

**A UI é toda desenhada por código — não há `res/layout/` nem `res/values/`.** Tudo é Canvas/Paint dentro de `MainActivity.java`.

| Quero mexer em... | Arquivo(s) |
|---|---|
| Painel/velocímetro, cores, fontes, engrenagem de Ajustes, wallpaper, modo demo, sincronização | `src/top/redsystems/speedometer/MainActivity.java` (80.592 bytes — arquivo principal, ~tudo da UI) |
| Paleta de cores do RPM | `src/top/redsystems/speedometer/RpmPalette.java` (15.061 bytes) |
| Gravação de GPS em segundo plano | `src/top/redsystems/speedometer/RideTrackerService.java` |
| Banco local de sessões GPS | `src/top/redsystems/speedometer/GpsRideStore.java` (banco `red-gps-rides.db`, tabelas `rides`/`samples`; **coordenadas deliberadamente não gravadas**) |
| Conexão BLE com a Athlon, telemetria, comandos Two-Step/Pops/Lenta, envio ao portal | `src/top/redsystems/garage/BridgeService.java` (32.666 bytes) |
| Tabelas de registradores da central | `src/top/redsystems/garage/Registry.java` (`x8200`, `x8210`, `x0240`, `x0280`, `x13F0`, …) |
| Protocolo de framing/escape da Athlon | `src/top/redsystems/garage/Protocol.java` |
| Token de acesso (AES/GCM, AndroidKeyStore alias `panel`) | `src/top/redsystems/garage/Vault.java` |
| Outbox de percursos / sincronização | `src/top/redsystems/garage/RideStore.java`, `RideSync.java` (POST `https://redsystems.top/athlon/api/rides/sync`) |
| Atualização OTA | `src/top/redsystems/garage/OtaUpdater.java`, `OtaReceiver.java`, `OtaJobService.java`, `OtaApkProvider.java` |
| Provisionamento (token via broadcast) | `src/top/redsystems/garage/ProvisionReceiver.java` |
| Logo/ícone, imagens, fontes, sons | `res/drawable/` (ex.: `red_garage.xml`, vetores), `res/drawable-nodpi/` (PNG/WebP: logos, `switch_*_on/off.png`), `res/font/` (16 TTF), `res/raw/`, `res/xml/` |
| Design de referência (cores, arco 240°, 40 segmentos, Orbitron/Rajdhani) | `C:\Users\ronal\Desktop\red-garage-design\tokens.json` + `README.md` (só referência — não é compilado) |
| Módulos JSON (paletas de RPM) | `red-speedometer/modules/*.json` — publica com `modules/publish-modules.ps1` para `~/athlon-client/public/modules/` na VM |

**Arquivos que NÃO devem ser confundidos:**
- `MainActivity.java` **na raiz** de `~/red-speedometer-build-20261108` (233 linhas) é uma cópia avulsa **não compilada** (o build usa só `src/**/*.java`) e contém lógica antiga (mediana de 3 amostras, filtro `*.35f + med*.65f`, rejeição de accuracy > 60 m). A versão compilada (`src/.../MainActivity.java`, 317 linhas) usa velocidade bruta (ver §7).
- `~/android-bridge` é a Ponte antiga (app separado) — não é o Garage.

---

## 7. Arquitetura básica (o suficiente para mexer)

- **Fluxo:** Athlon M250-X ⇄ BLE ⇄ celular (BridgeService) ⇄ HTTPS ⇄ VM/portal ⇄ app.
- **MainActivity** (`Activity`, `LocationListener`): painel em paisagem desenhado em Canvas (`MainActivity$Cockpit`), GPS via `LocationManager.GPS_PROVIDER` com `requestLocationUpdates(..., 0, 0, ...)`. Velocidade: `raw = max(0, loc.getSpeed()*3.6f)`; `filtered = raw<1 ? 0 : raw` — **bruta, sem mediana/filtro** na versão compilada. `speedAccuracy = getSpeedAccuracyMetersPerSecond()*3.6f`. Distância só soma se accuracy ≤ 35 m, `dt` ≤ 3000 ms e segmento < 150 m. Gravação de GPS ~1 amostra/s.
- **BridgeService** (`Service`, foreground `connectedDevice`): procura `ATHLON_76551`, BLE `FFE0/FFE1`, lê descritor/licença, carrega eixos/estados/curvas, pede telemetria em ciclo de ~250 ms, POST para `https://redsystems.top/athlon/api/<route>` com `Authorization: Bearer <token>`. Tem fila de comandos de recurso (Two-Step, Pops and Bangs, Lenta Two-Step — esta exige TPS < 5%) e flag `remoteEnabled` (nunca é posta como verdadeira na fonte 0.67.2 — escrita remota bloqueada nessa versão; na 0.67.27, conferir no código do PC).
- **RideTrackerService**: gravação GPS em foreground com tela apagada; mesma fórmula `getSpeed()*3.6f`.
- **GpsRideStore**: SQLite `red-gps-rides.db` no celular; sincroniza em lotes; **não grava coordenadas**.
- **RideStore/RideSync**: SQLite `rides-v1.db` (outbox durável; ACK nunca apaga a cópia local); sync via `JobService` (JOB=765510).
- **OTA:** `OtaUpdater` (checagem/instalação), `OtaReceiver` (resultado do `PackageInstaller`), `OtaJobService` (job periódico). Ver §8.
- **Portal (`~/athlon-client` na VM):** `server.py` (Python, porta local 8765, publicado em `https://redsystems.top/athlon/`), `control.py`, `protocol.py`, `registry.py`, `rides.py`, `gps_rides.py`, `public/` (front-end + APKs + manifestos OTA), `data/` (SQLite vivo: `rides.sqlite3`, `gps-rides.sqlite3`, `frames.ndjson*`, `deploy-backups/`). Endpoints usados pelo app: `POST /api/rides/sync`, `POST /api/gps-rides/sync`, `GET gps-rides/<id>`, `POST /api/ingest`, `/api/bridge/poll|map|result`, `/api/commands`, `GET /api/rides`, `/api/health`, etc.

---

## 8. Fluxo de OTA

**Publicar uma versão via OTA (PowerShell no PC, cwd `red-speedometer`):**

```powershell
./ota/publish-ota.ps1 -ReleaseNotes 'Descrição da versão'
```

O script: lê package/version do manifest, calcula o SHA-256 de `out/RED-Garage.apk`, monta o JSON do manifesto e envia por `scp`/`ssh` para `~/athlon-client/public/` na VM — como `RED-Garage-next.apk` + `RED-Garage-next-update.json` quando o pacote é `top.redsystems.garage` (ou `RED-Garage.apk` + `RED-Garage-update.json` quando era `top.redsystems.athlonbridge`). O envio é atômico (`*.new` + `mv -f`).

**Manifestos atuais em `~/athlon-client/public/`:**

```json
{"package": "top.redsystems.garage", "versionCode": 96, "versionName": "0.67.27",
 "apkUrl": "https://redsystems.top/athlon/RED-Garage-next.apk",
 "sha256": "8080b22a6d0ce7e36d07cc1558b5a86b49db54eec79e1b7e49a45d634b32f0fe",
 "releaseNotes": "Telemetria Athlon local via Bluetooth, independente da VM. Nuvem apenas indica status online/offline; registros sincronizam quando a rede volta."}
```

```json
{"package": "top.redsystems.athlonbridge", "versionCode": 71, "versionName": "0.67.2",
 "apkUrl": "https://redsystems.top/athlon/RED-Garage.apk",
 "sha256": "9893925a8e8eb28b86ae963331f8c97e48ac72b944a2b7d8402e4d3ec55cc0ab",
 "releaseNotes": "0.67.2: versão de validação OTA; corrige o fechamento do fluxo de escrita antes do commit e exibe versão/crédito na engrenagem."}
```

(SHA-256 dos dois APKs conferidos na VM — batem com os manifestos.)

**Como o app verifica (fonte 0.67.2, `OtaUpdater.java`):** `GET https://redsystems.top/athlon/RED-Garage-update.json?t=<ms>` (5 s connect / 8 s read, `Cache-Control: no-cache`, máx. 128 KB); exige `package` e `apkUrl` exatamente iguais às constantes e `sha256` com 64 hex; se `versionCode > instalado`, baixa o APK (limite 50 MB), confere SHA-256, verifica package + versionCode + **certificado de assinatura igual ao instalado**, e instala via `PackageInstaller` (`USER_ACTION_NOT_REQUIRED`, callback em `OtaReceiver`). Checagem automática a cada 6 h via `OtaJobService` (job 7303, periódico 12 h), na `onResume` e sob demanda no botão "VERIFICAR" dos Ajustes.

**Outros APKs em `~/athlon-client/public/`:** `RED-Garage-0.66.apk` (code 68), `RED-Garage-modules-bootstrap.apk` (0.67.14, code 83), `PonteAthlon.apk` (0.12).

**Scripts auxiliares de deploy do portal (VM, só referência):** `~/apk_remote.py` (publica a Ponte com backup atômico), `~/update_remote.py` (atualiza o serviço Athlon a partir de `~/athlon-update.zip`, valida conjunto de arquivos, `py_compile`, restart com rollback), `~/install-athlon-20261102.py` (instalação inicial).

---

## 9. O que NÃO fazer (armadilhas conhecidas)

1. **Não compile no PC** — não há JDK/SDK lá; só na VM.
2. **Não trate a VM como fonte canônica** — `~/red-speedometer-build-20261108` é a 0.67.2 defasada (pacote antigo). A fonte canônica é o PC (0.67.27). A fonte da 0.67.27 **não existe na VM**, só no PC.
3. **Não confunda a `MainActivity.java` da raiz da VM com a compilada** — a da raiz é antiga e não entra no build (ver §6).
4. **Não esqueça o bump manual de versão** — `build_apk.py` não incrementa; sem `versionCode` maior, o OTA não detecta a atualização (e o Android pode recusar instalar por cima).
5. **Não confie na saída vazia do comando de build** — o build leva ~45–60 s; confirme com `ps`/`pgrep` + `ls -l` do APK e `apksigner verify`.
6. **Não envie arquivos para o diretório errado em `res/`** — incidente em 12/11: `vm_cloud.svg` foi enviado para `res/drawable/` em vez de `res/raw/`, e dois rebuilds não regeneraram o APK. Confira o destino de cada `scp` e o `mtime` do APK gerado.
7. **Não publique OTA com hash antigo** — em 09/11 uma publicação usou hash desatualizado e precisou ser republicada; o `publish-ota.ps1` calcula o hash do APK atual, então sempre regenere o APK antes de publicar.
8. **Não assuma que o Poco está acessível** — em 09/11 o Poco ficou offline no fim do dia (falha de reconexão 23:03–23:11) e em 12/11 houve "instalação abortada" por permissões/MIUI. Verifique `adb devices` antes de instalar.
9. **Não edite o `athlon-client` do PC esperando que seja o atual** — é uma cópia de 02–09/11/2026, anterior à correção GPS-speed de 08/12/2026 na VM; `data/` no PC tem só `config.json`, sem dados vivos.
10. **Não exponha a senha de assinatura** — ela vive em `~/athlon-android-build/signing/password` (modo 600); os scripts a referenciam por caminho (`--ks-pass file:...`), nunca em texto.
11. **Não mexa na Ponte (`~/android-bridge`) achando que é o Garage** — é um app separado (0.12), sem GPS/OTA.
12. **Cuidado com o `README.md` da fonte** — está desatualizado (fala em "protótipo 0.16" e 0.67.11/0.67.8); a versão real está no `AndroidManifest.xml`.

---

## 10. NÃO CONFIRMADO

- Momento exato da mudança minSdk 26→31 e do salto 0.6→0.13 (sessão 08/11).
- Texto literal completo da tentativa de build remoto da Ponte via heredoc (09/11, falhou; não preservado de forma legível).
- Início do script Python que gerou a base 0.66 (TRUNCADO na sessão; fim preservado).
- Causa exata da não-regeneração do APK nos rebuilds de 12/11 às 13:00/13:02 — o SVG em `drawable/` é só inferência.
- Passo intermediário do bump 67→69 (09/11).
- Se a 0.67.27 foi instalada no Poco via OTA na sessão 12/11 — instalação **não** verificada nessa sessão (`adb` vazio no fim).
- Esquemas de assinatura (v3.1/v4) individuais do APK 0.67.27 — verificado v3 apenas nos APKs 0.67.2 e Ponte.
- Versão do `zipalign` — a ferramenta não expõe `--version`.
- Como/onde foi feito o último build do PC (12/11 10:04), já que o SDK não está mais no PC — NÃO CONFIRMADO.
- Se `remoteEnabled` (escrita remota) continua bloqueado na 0.67.27 — confirmado bloqueado só na fonte 0.67.2; conferir no código do PC antes de afirmar.

---

## 11. Resumo em 5 passos (colar na parede)

1. **Editar** no PC, em `C:\Users\ronal\Documents\Codex\2026-10-31\oi\red-speedometer` (UI quase toda em `MainActivity.java`).
2. **Bump** manual no `AndroidManifest.xml` (`.Replace` de `versionCode`/`versionName`).
3. **Enviar + compilar na VM:** `scp` dos arquivos alterados para `~/red-speedometer-build-20261108/` + `ssh ... 'cd ... && python3 build_apk.py'` (aguardar ~60 s e confirmar com `ls -l` + `apksigner verify`).
4. **Trazer de volta:** `scp ubuntu@redsystems.top:.../out/RED-Garage.apk red-speedometer/out/RED-Garage.apk`.
5. **Instalar:** `adb install -r` no Poco — ou publicar OTA com `./ota/publish-ota.ps1 -ReleaseNotes '...'`.

---

## 12. Rollback do Garage 2.0 (2026-12-10)

- A branch `garage-2.0` (0.68.0/code 97 e 0.69.0/code 98) foi **apagada**
  no GitHub e em todas as cópias locais a pedido de Ronald, que não
  aprovou o novo visual. A `main` nunca foi tocada pela 2.0.
- Rollback publicado via OTA como **0.67.28, versionCode 99**: código
  idêntico ao da 0.67.27 estável; só o número subiu porque o OTA só
  oferece atualização com `versionCode` maior que o instalado.
- Fonte canônica no PC e diretório de build da VM foram restaurados para
  o conteúdo exato da `main` antes do build do rollback.
- Lição: mudança de visual precisa de aprovação no esboço antes de
  implementar no app, e a palavra final sobre o visual é do Ronald
  depois de ver no celular.
- Detalhe em `notas/2026-12-10-rollback-garage-2.0.md`.
