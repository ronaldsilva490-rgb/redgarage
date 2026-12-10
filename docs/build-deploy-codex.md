# RED Garage — Comandos exatos de build/deploy extraídos das sessões do Codex

**Fonte:** 3 arquivos de sessão do Codex no PC Windows de Ronald (`C:\Users\ronal\.codex\sessions\`), lidos via SSH (somente leitura). Cada linha `.jsonl.zst` foi parseada; os comandos abaixo são os literais executados via `tools.exec_command` (campo `cmd` + `workdir`), com o resultado registrado na sessão. Horários das sessões estão em UTC; entre parênteses, America/Sao_Paulo (UTC−3). Os nomes dos arquivos de sessão usam o horário local (−03).

| Sessão (arquivo) | Janela de atividade (UTC) | Resumo |
|---|---|---|
| `2026/11/08/rollout-2026-11-08T19-29-47-..._01a1bd48-....jsonl.zst` | 08/11 22:30 → 09/11 02:59 | Dissecção do GPS_SpeedoMeter, design do app, primeiros builds v0.1–v0.29 |
| `2026/11/09/rollout-2026-11-09T00-00-47-..._01a1be40-....jsonl.zst` | 09/11 03:00 → 23:11 | Ciclo scp→VM→build→APK→adb install, v0.29→v0.67 + OTA |
| `2026/11/12/rollout-2026-11-12T07-24-32-..._01a1cf49-....jsonl.zst` | 12/11 10:24 → 13:04 | Staging `/tmp/garage-modules-stage`, v0.67.24→v0.67.27, OTA no Poco |

**Chave/host (todas as sessões):** `ssh/scp -i C:\Users\ronal\.ssh\oracle_vm ubuntu@redsystems.top` (na sessão 11/12, a chave aparece como `$key=Join-Path $env:USERPROFILE '.ssh\oracle_vm'`).

**Dispositivo de teste:** Poco, `adb` via Wi-Fi — `192.168.1.115:5555` (08/11), `192.168.1.115:42049` (09/11), `192.168.1.113:39329` (12/11); modelo `22111317PG` (`moonstone_p_global`).

**Detalhe importante do executor:** o wrapper do Codex retorna após ~10 s (`yield_time_ms` 1000–10000) com saída vazia enquanto o build continua rodando na VM (build leva ~45–60 s). Por isso quase todos os comandos de build retornam `{"output":""}` e a confirmação vem depois, com `ps`/`pgrep` ou pelo `ls -l` do APK. Não é erro — é o comportamento normal registrado nas sessões.

**Versão:** o `build_apk.py` **não** incrementa versão. Todo bump é manual: via PowerShell `.Replace(...)` no `AndroidManifest.xml` ou via `tools.apply_patch` no mesmo arquivo.

---

## 0. O que o `build_apk.py` faz na VM (conteúdo lido na sessão 09/11, 04:00 UTC)

```python
"""Build the standalone RED Speedo APK using the SDK installed for RED Android builds."""
root = Path(__file__).resolve().parent
home = Path.home()
work = home / "athlon-android-build"
sdk = work / "sdk"
android = sdk / "android-34" / "android.jar"
tools = sdk / "android-15"
out = root / "out"
# ...
run("javac", "-encoding", "UTF-8", "-source", "17", "-target", "17",
    "-classpath", android, "-d", classes, *java_sources)
run(tools / "d8", "--lib", android, "--min-api", "31", "--output", dex,
    *classes.glob("**/*.class"))
run(tools / "aapt2", "compile", "--dir", root / "res", "-o", out / "resources.zip")
run(tools / "aapt2", "link", "-o", out / "unsigned.apk", "-I", android,
    "--manifest", root / "AndroidManifest.xml", out / "resources.zip")
with zipfile.ZipFile(out / "unsigned.apk", "a", zipfile.ZIP_DEFLATED) as apk:
    apk.write(dex / "classes.dex", "classes.dex")
run(tools / "zipalign", "-f", "4", out / "unsigned.apk", out / "aligned.apk")
keys = work / "signing"
run(tools / "apksigner", "sign", "--ks", keys / "bridge.p12",
    "--ks-pass", "file:" + str(keys / "password"), "--out", out / "RED-Garage.apk", out / "aligned.apk")
run(tools / "apksigner", "verify", "--verbose", out / "RED-Garage.apk")
print("APK:", out / "RED-Garage.apk")
```

Ou seja, na VM: `javac` (JDK 17, `android-34/android.jar`) → `d8` (`--min-api 31`) → `aapt2 compile` (res) → `aapt2 link` (manifest) → injeta `classes.dex` → `zipalign -f 4` → `apksigner sign` (chave `~/athlon-android-build/signing/bridge.p12`, senha em `~/athlon-android-build/signing/password`) → `apksigner verify --verbose`. Saída: `out/RED-Garage.apk` (nas primeiras builds de 08/11 o nome era `out/RED-Speedo.apk`). Verificação registrada: `Verified using v3 scheme (APK Signature Scheme v3): true`, `Number of signers: 1`.

**Build local no PC não funciona** (confirmado 08/11 23:08:57 UTC e 12/11 13:00:15 UTC):

```powershell
python red-speedometer\build_apk.py
# Resultado: exit 1 — FileNotFoundError: [WinError 2] O sistema não pode encontrar o arquivo especificado
# (javac não existe no PC; o build SÓ roda na VM)
```

## 0.1 O que o `ota/publish-ota.ps1` faz (conteúdo lido na sessão 12/11)

```powershell
$ErrorActionPreference = 'Stop'
$apkPath = Join-Path $repoRoot 'out\RED-Garage.apk'
if (-not (Test-Path -LiteralPath $apkPath)) { throw "APK assinado não encontrado: $apkPath" }
$versionCode = [int]$manifest.manifest.versionCode
$versionName = [string]$manifest.manifest.versionName
$sha256 = (Get-FileHash -LiteralPath $apkPath -Algorithm SHA256).Hash.ToLowerInvariant()
$apkName = if ($package -eq 'top.redsystems.garage') { 'RED-Garage-next.apk' } else { 'RED-Garage.apk' }
$apkUrl = "https://redsystems.top/athlon/$apkName"
# ... monta o JSON do manifesto (versionCode, versionName, apkUrl, sha256, releaseNotes)
& scp -i $SshKey $apkPath ($remote + ($apkName + '.new'))
if ($LASTEXITCODE -ne 0) { throw 'Falha ao enviar o APK para a VM.' }
$remoteApk = "/home/ubuntu/athlon-client/public/$apkName"
& ssh -i $SshKey $SshTarget "mv -f '$remoteApk.new' '$remoteApk' && mv -f '$remoteManifest.new' '$remoteManifest'"
Write-Host "Publicado RED Garage $versionName ($versionCode) em $apkName"
Write-Host "SHA-256: $sha256"
Remove-Item -LiteralPath $stage -Recurse -Force -ErrorAction SilentlyContinue
```

Em 09/11 o pacote era `top.redsystems.athlonbridge` → publica `RED-Garage.apk` + `RED-Garage-update.json`. Em 12/11 o pacote é `top.redsystems.garage` → publica `RED-Garage-next.apk` + `RED-Garage-next-update.json`.

---

## 1. Sessão 08/11 — design do app + primeiros builds (v0.1 → v0.29)

**Diretórios de trabalho (cwd):** `C:\Users\ronal\Documents\Codex\2026-10-31\oi` (maioria), `...\oi\red-speedometer` (38 cmds), `...\oi\athlon-client` (11), `...\oi\android-bridge` (3).
**Totais na sessão:** 57 invocações de `python3 build_apk.py` na VM; 35 `adb install`.

### 1.1 Pedidos do usuário (ordem)

1. `22:30:22 UTC` — "GPS_SpeedoMeter_v1.3.2.apk na area de trabalho / destrincha esse app pra mim"
2. `22:37:17 UTC` — "a gente conseguiria criar nosso proprio app desse, porem muito mais inteligente e preciso?"
3. `22:40:12 UTC` — "eu quero um app lindo, com GPS e logica de mostrar a velocidade extremamente precisa. identidade da RED, um modo painel... poderiamos até mesmo conectar ele ao athlon e fazer exibir algo legal, um modo painel com varias informações da moto e tal. consegue fazer um esboço de como ele pareceria pra eu ver?"
4. `22:42:46 UTC` — "voce acha que vamos conseguir resolver o problema do speedometer?"
5. `22:43:43 UTC` — "eu preciso que funcione."
6. `22:54:22 UTC` — "cade a identidade red?"
7. `22:59:17 UTC` — "procure skills de frontend e design de apps na internet, pegue referencias, deixe o design top, com detalhes de vermelho, preto, neon vermelho, identidade red, tudo"
8. `23:07:01 UTC` — "ridiculo. ta parecendo app de pobre. quero algo moderno, futurista, quero uma logo vetorizada pro RED Garage, melhor que escrito com texto. quero sentir que to olhando pro painel duma moto, nao pra um app todo fudido"
9. `23:36:38 UTC` — "tu deve ta de brincadeira kkkkkk / olha na area de trabalho a pasta red-garage-design / vamos usar esse design, adaptar ao nosso projeto. / o design é esse. so adaptar. / nao quero abas, é tudo num modo painel, paisagem, top;"

### 1.2 Design decidido/criado (arquivos de design referenciados)

**Pasta de design (Desktop, criada por Ronald/outra IA antes da sessão):** `C:\Users\ronal\Desktop\red-garage-design\`

```text
C:\Users\ronal\Desktop\red-garage-design\tokens.json        (739 bytes, 08/11/2026 23:20:54)
C:\Users\ronal\Desktop\red-garage-design\README.md          (3520 bytes, 08/11/2026 23:20:54)
C:\Users\ronal\Desktop\red-garage-design\reference\portrait.html
C:\Users\ronal\Desktop\red-garage-design\reference\landscape.html
C:\Users\ronal\Desktop\red-garage-design\assets\gauge.svg
```

Depois surgiu também `C:\Users\ronal\Desktop\red-garage-design\red-garage-switches\components\C-modulo-iluminado_two-step_off.svg` e `..._on.svg` (módulos iluminados dos interruptores).

**Conteúdo literal do `README.md` (lido na sessão, 23:36:49 UTC):**

```text
# RED Garage - Design de referencia (velocimetro de moto)

Prompt sugerido para o Codex:
> Adapte o esqueleto do meu APK para seguir o design em /reference e /tokens.json. Layout paisagem = painel principal (reference/landscape.html), retrato = reference/portrait.html. Use os dados reais descritos abaixo no lugar dos valores de exemplo. Nao altere a logica de GPS/Bluetooth que ja existe, apenas ligue-a a UI.

## Conteudo
- reference/landscape.html e portrait.html: mockups em HTML puro (abra no navegador). Sao REFERENCIA VISUAL, nao codigo para copiar.
- assets/gauge.svg: velocimetro/arco de RPM isolado (necessita fontes Orbitron/Rajdhani).
- tokens.json: cores, fontes e geometria do arco.

## Identidade
Futurista, so preto e vermelho neon. Fundo #07070A com brilho radial #2C0711 atras do velocimetro. Cards escuros com borda #4A0D17 e cantos de 10dp. Efeito neon = glow vermelho (#FF1F3D) em numeros, arco e icones. Fontes: Orbitron para numeros/logo, Rajdhani para rotulos em caixa alta com letter-spacing. Adicione as fontes em res/font (Google Fonts, licenca OFL).

## Telas
Frame de referencia: paisagem 844x390, retrato 390x844 (escale por dp/proporcao).

### Paisagem (principal, forcar tela cheia, manter tela ligada)
- Topo: logo RED GARAGE, relogio no centro, modo de conducao a direita.
- Centro: arco de RPM (240 graus) com a velocidade GRANDE no meio (KM/H abaixo), leitura numerica de RPM acima da velocidade, caixa da MARCHA abaixo.
- Coluna esquerda (cards): Temp. motor (barra), Combustivel (barra), Bateria (V), Trip A (km).
- Coluna direita (cards): Athlon Bluetooth (status), Sinal GPS (4 barras + satelites), Altitude, Autonomia.

### Retrato
Mesmo velocimetro no topo, grade 2x2/3x2 de cards abaixo e aviso para girar o celular. Deve reorganizar automaticamente ao girar (sem perder conexao BT/GPS).

## Dados (valores do mockup sao fixos de exemplo)
- Velocidade: GPS (Location.getSpeed() m/s x 3.6 = km/h). Suavizar levemente; zerar abaixo de ~2 km/h.
- RPM, marcha, temp. motor, bateria, combustivel: vindos do modulo Athlon via Bluetooth (usar o protocolo/parsing ja existente no projeto).
- Status Athlon: Conectado / Conectando / Desconectado (estado visivel no card).
- Sinal GPS: barras (0-4) a partir da precisao (Location.getAccuracy()) e/ou satelites usados (GnssStatus). Mostrar "SEM SINAL" quando sem fix.
- Altitude: Location.getAltitude(). Trip A: acumulado de distancia por GPS, com reset. Autonomia: estimativa por combustivel (se o Athlon fornecer).

## Arco de RPM (como desenhar)
- Faixa de 0 a 14000 rpm, 240 graus. No Android Canvas.drawArc: inicio 150 graus, varredura 240 graus (sentido horario, comeca embaixo a esquerda e termina embaixo a direita).
- 40 segmentos (traco 1.8 / vazio 0.7 em unidades de 100). Camadas: (1) todos os segmentos apagados #2E0910; (2) zona de redline (>= 12000 rpm) em #8A1226; (3) segmentos acesos #FF1F3D ate rpm/14000 da varredura, com glow (BlurMaskFilter ou camada com blur).
- Rotulos 0,2,4,...,14 (x1000) por dentro do arco. Em Compose: Canvas + drawArc com StrokeCap.Butt; no View system: View customizada.
- Opcional: quando rpm >= redline, acender todo o arco em vermelho forte e piscar.

## Notas
- Manter contraste: textos secundarios #C9B0B6 sobre fundo escuro.
- Alvos de toque >= 48dp. Evitar animacoes pesadas (rodar a 60fps no celular, usar valores animados com animateFloatAsState/ValueAnimator).
- O mockup nao define configuracoes, scanner de dispositivos BT nem tela de permissoes: criar seguindo o mesmo estilo.
```

**`tokens.json` (literal):**

```json
{
  "colors": {
    "bg": "#07070A", "bgGlow": "#2C0711", "card": "#18060B", "cardBorder": "#4A0D17",
    "neonRed": "#FF1F3D", "redText": "#FF5468", "redlineSegment": "#8A1226",
    "segmentOff": "#2E0910", "textPrimary": "#FFFFFF", "textLabel": "#C9B0B6"
  },
  "fonts": { "numbers": "Orbitron (500, 800)", "labels": "Rajdhani (500, 700)" },
  "gauge": {
    "startAngleDeg": 150, "sweepDeg": 240, "rpmMax": 14000, "redlineFromRpm": 12000,
    "segments": 40, "strokeWidth": 16, "viewBox": "300x275",
    "center": [150, 150], "radius": 130
  },
  "frames": { "landscape": [844, 390], "portrait": [390, 844] }
}
```

**Mockup `reference/landscape.html` (valores de exemplo):** 844×390, gradiente radial `#2c0711 → #07070a`; topo: logo RED GARAGE (triângulo SVG), relógio `18:42`, "Modo esporte"; centro: velocímetro `126 km/h`, `8.400 RPM`, marcha `4`; esquerda: Temp. motor 92 °C (58%), Combustível 64%, Bateria 13.8 V, Trip A 128.4 KM; direita: Athlon · Bluetooth CONECTADO, Sinal GPS 14 SAT · FORTE, Altitude 812 M, Autonomia 186 KM.

**O que foi feito com o design na sessão (comandos literais):**

```powershell
# 23:36:49 UTC — ler os arquivos de design
Get-Content -LiteralPath C:\Users\ronal\Desktop\red-garage-design\README.md; Get-Content -LiteralPath C:\Users\ronal\Desktop\red-garage-design\tokens.json; Get-Content -LiteralPath C:\Users\ronal\Desktop\red-garage-design\reference\landscape.html; Get-Content -LiteralPath C:\Users\ronal\Desktop\red-garage-design\assets\gauge.svg
# Resultado: sucesso (12905 chars)

# 23:38:10 UTC — baixar as fontes do Google Fonts para res/font
New-Item -ItemType Directory -Force red-speedometer\res\font | Out-Null; python -c "import urllib.request,pathlib; p=pathlib.Path('red-speedometer/res/font'); files={'orbitron_variable.ttf':'https://raw.githubusercontent.com/google/fonts/main/ofl/orbitron/Orbitron%5Bwght%5D.ttf','rajdhani_medium.ttf':'https://raw.githubusercontent.com/google/fonts/main/ofl/rajdhani/Rajdhani-Medium.ttf','rajdhani_bold.ttf':'https://raw.githubusercontent.com/google/fonts/main/ofl/rajdhani/Rajdhani-Bold.ttf','OFL.txt':'https://raw.githubusercontent.com/google/fonts/main/ofl/orbitron/OFL.txt'}; [(urllib.request.urlretrieve(u,p/n)) for n,u in files.items()]; print([(x.name,x.stat().st_size) for x in p.iterdir()])"
# Resultado: sucesso — [('OFL.txt', 4426), ('orbitron_variable.ttf', 38576), ('rajdhani_bold.ttf', 400680), ('rajdhani_medium.ttf', 384348)]

# 23:39:24 UTC — baixar OFL da Rajdhani
python -c "import urllib.request,pathlib; urllib.request.urlretrieve('https://raw.githubusercontent.com/google/fonts/main/ofl/rajdhani/OFL.txt',pathlib.Path('red-speedometer/res/font/RAJDHANI-OFL.txt'))"; Get-Content red-speedometer\src\top\redsystems\speedometer\MainActivity.java | Select-Object -Skip 45 -First 90
# Resultado: sucesso

# 23:43:11 UTC — mover as licenças OFL para licenses/
New-Item -ItemType Directory -Force red-speedometer\licenses | Out-Null; Move-Item -LiteralPath red-speedometer\res\font\OFL.txt -Destination red-speedometer\licenses\Orbitron-OFL.txt; Move-Item -LiteralPath red-speedometer\res\font\RAJDHANI-OFL.txt -Destination red-speedometer\licenses\Rajdhani-OFL.txt
# Resultado: sucesso

# 23:44:31 UTC — copiar o design de referência para dentro do projeto
New-Item -ItemType Directory -Force red-speedometer\design-reference | Out-Null; Copy-Item -LiteralPath C:\Users\ronal\Desktop\red-garage-design\README.md,C:\Users\ronal\Desktop\red-garage-design\tokens.json -Destination red-speedometer\design-reference; Copy-Item -LiteralPath C:\Users\ronal\Desktop\red-garage-design\reference,C:\Users\ronal\Desktop\red-garage-design\assets -Destination red-speedometer\design-reference -Recurse
# Resultado: sucesso
```

**Logo vetorizada criada** (`red-speedometer\res\drawable\red_garage.xml`, lido 23:43:20 UTC) — escudo com "R", traço `#F3263B`:

```xml
<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="160dp" android:height="160dp" android:viewportWidth="160" android:viewportHeight="160">
    <path android:fillColor="#09090C" android:strokeColor="#F3263B" android:strokeWidth="5" android:pathData="M80,7 L143,39 L143,93 C143,123 114,142 80,153 C46,142 17,123 17,93 L17,39 Z" />
    <path android:fillColor="#111115" android:strokeColor="#4B252C" android:strokeWidth="1.5" android:pathData="M80,17 L133,44 L133,92 C133,115 111,131 80,142 C49,131 27,115 27,92 L27,44 Z" />
    <path android:fillColor="#00000000" android:strokeColor="#F2ECEE" android:strokeWidth="8" android:strokeLineCap="square" android:strokeLineJoin="round" android:pathData="M49,101 L49,55 L74,55 C91,55 96,78 78,83 L101,101 M58,73 L76,73" />
    <path android:fillColor="#00000000" android:strokeColor="#F3263B" android:strokeWidth="8" android:strokeLineCap="square" android:pathData="M111,56 L96,56 M112,73 L98,73 M111,91 L94,91" />
    <path android:fillColor="#00000000" android:strokeColor="#F3263B" android:strokeWidth="3" android:pathData="M41,119 L119,119" />
</vector>
```

**Identidade RED do portal (referência lida 22:54:40 UTC, `athlon-client\public\style.css`):** `--bg:#0c0b0c; --ink:#f6f2f2; --muted:#a89a9f; --red:#ff665b; --red-hot:#ff5145; --green:#8ed4b0; --amber:#e8be7e`, logo `athlon-client\public\red-logo.png` (178222 bytes).

**README do protótipo v0.2 (lido 23:05:45 UTC):** velocidade GPS `Location.getSpeed()` m/s × 3,6; rejeita amostras antigas e com precisão ruim; mediana curta de até 3 amostras + filtro leve; precisão horizontal mostrada separadamente; máxima/distância/duração do passeio; identidade: emblema RED Systems, carvão/coral, arco 0–180 km/h; passeio ainda não salvo ao fechar; sem serviço de GPS em segundo plano; painel Athlon ainda não conectado nessa build.

### 1.3 Sequência de build/deploy da sessão 08/11 (ordem cronológica, UTC)

```powershell
# 22:30:28 UTC — localizar o APK original e as ferramentas (cwd: oi)
Get-ChildItem -Path "$env:USERPROFILE\Desktop" -Filter "GPS_SpeedoMeter_v1.3.2.apk" -Recurse -ErrorAction SilentlyContinue | Select-Object -ExpandProperty FullName; Get-Command jadx, apktool, aapt, adb -ErrorAction SilentlyContinue | Select-Object Name,Source
# Resultado: C:\Users\ronal\Desktop\GPS_SpeedoMeter_v1.3.2.apk; adb.exe (via WinGet scrcpy). jadx/apktool/aapt NÃO encontrados.

# 22:30:37 UTC — listar projeto, checar java/python/adb (cwd: oi)
Get-ChildItem -Force | Select-Object Name,Mode; Get-Command java, python, py, unzip, tar -ErrorAction SilentlyContinue | Select-Object Name,Source; adb devices -l
# Resultado: pastas android-bridge, athlon-client, outputs, work; python.exe, py.exe, tar.exe; adb daemon iniciou; nenhum dispositivo listado.

# 22:31:06 UTC e 22:32:07 UTC — instalar androguard para dissecar o APK
python -m pip install --quiet androguard
python -m pip install androguard
# Resultado: sucesso — androguard 4.1.4 (+ ipython 9.18.1, dataset 2.0.0, alembic 1.20.1)

# 22:46:19 UTC — checar SDK na VM antes do primeiro build (cwd: oi)
ssh -i "$env:USERPROFILE\.ssh\oracle_vm" -o BatchMode=yes -o ConnectTimeout=10 ubuntu@redsystems.top 'test -d ~/athlon-android-build/sdk && echo sdk-ok; test -x ~/athlon-android-build/sdk/android-15/aapt2 && echo tools-ok; java -version 2>&1 | head -1; ls -d ~/athlon-android-build/sdk/android-*/android.jar 2>/dev/null | tail -3'
# Resultado: sdk-ok / tools-ok / openjdk version "17.0.20.1" 2026-08-18 / /home/ubuntu/athlon-android-build/sdk/android-34/android.jar

# 22:46:32 UTC — copiar logo da ponte para o speedo (FALHOU: pasta de destino não existia)
New-Item -ItemType Directory -Path 'red-speedometer\res\drawable-nodpi' -Force | Out-Null; Copy-Item -LiteralPath 'android-bridge\res\drawable-nodpi\red_logo.png' -Destination 'red-speedometer\res\drawable-nodpi\red_logo.png' -Force; ssh -i "$env:USERPROFILE\.ssh\oracle_vm" -o BatchMode=yes ubuntu@redsystems.top 'test ! -e ~/red-speedometer-build-20261108 && echo free'
# Resultado: Copy-Item falhou — Could not find a part of the path '...\red-speedometer\res\drawable-nodpi\red_logo.png'. (O ssh no fim nem chegou a rodar na mesma chamada.)

# 22:47:08 UTC — confirmar que o diretório de build não existe na VM
ssh -i "$env:USERPROFILE\.ssh\oracle_vm" -o BatchMode=yes ubuntu@redsystems.top 'test ! -e ~/red-speedometer-build-20261108 && echo free'
# Resultado: free

# 22:47:13 UTC — PRIMEIRO UPLOAD + PRIMEIRO BUILD (FALHOU: subdiretório errado)
scp -i "$env:USERPROFILE\.ssh\oracle_vm" -r red-speedometer ubuntu@redsystems.top:~/red-speedometer-build-20261108; ssh -i "$env:USERPROFILE\.ssh\oracle_vm" -o BatchMode=yes ubuntu@redsystems.top 'cd ~/red-speedometer-build-20261108/red-speedometer && python3 build_apk.py'
# Resultado: exit_code 1 — "bash: line 1: cd: /home/ubuntu/red-speedometer-build-20261108/red-speedometer: No such file or directory"
# (o scp -r copiou o CONTEÚDO de red-speedometer direto para ~/red-speedometer-build-20261108, sem criar o subdir)

# 22:47:21 UTC — inspecionar o que foi parar na VM
ssh -i "$env:USERPROFILE\.ssh\oracle_vm" -o BatchMode=yes ubuntu@redsystems.top 'ls -la ~/red-speedometer-build-20261108 | head -30'
# Resultado: sucesso (lista do diretório)

# 22:47:2x UTC — BUILD CORRIGIDO (caminho certo)
ssh -i "$env:USERPROFILE\.ssh\oracle_vm" -o BatchMode=yes ubuntu@redsystems.top 'cd ~/red-speedometer-build-20261108 && python3 build_apk.py'
# Resultado: sucesso (saída vazia no retorno de 10 s; build continuou em background)

# 22:47:xx UTC — PRIMEIRO DOWNLOAD + CONNECT + INSTALL v0.1
scp -i "$env:USERPROFILE\.ssh\oracle_vm" ubuntu@redsystems.top:~/red-speedometer-build-20261108/out/RED-Speedo.apk outputs/RED-Speedo-v0.1.apk; Get-FileHash outputs\RED-Speedo-v0.1.apk -Algorithm SHA256; Get-Item outputs\RED-Speedo-v0.1.apk | Select-Object Length; adb connect 192.168.1.115:5555; adb devices -l
adb install -r outputs\RED-Speedo-v0.1.apk; adb shell monkey -p top.redsystems.speedometer 1
adb shell pm list packages | Select-String 'top.redsystems.speedometer'; adb shell dumpsys package top.redsystems.speedometer | Select-String 'versionName|versionCode|userId'; adb shell dumpsys activity activities | Select-String 'top.redsystems.speedometer'
# Resultado do install (22:50:59 UTC, após reconnect): "Performing Streamed Install / Success".
# Dispositivo: 192.168.1.115:5555, product moonstone_p_global, model 22111317PG.
# Houve um "device offline" no meio (22:49:45 UTC: "adb.exe: device offline"), resolvido com:
adb disconnect 192.168.1.115:5555; adb connect 192.168.1.115:5555; adb devices -l
# Resultado: connected to 192.168.1.115:5555
```

**Ciclo padrão que se repetiu depois (upload incremental → build → download → install → verificação por screenshot):**

```powershell
# Upload incremental (só o arquivo alterado + manifest)
scp -i "$env:USERPROFILE\.ssh\oracle_vm" red-speedometer/src/top/redsystems/speedometer/MainActivity.java ubuntu@redsystems.top:~/red-speedometer-build-20261108/src/top/redsystems/speedometer/MainActivity.java; ssh -i "$env:USERPROFILE\.ssh\oracle_vm" -o BatchMode=yes ubuntu@redsystems.top 'cd ~/red-speedometer-build-20261108 && python3 build_apk.py'
# Download + install + abrir + screenshot (padrão v0.1/v0.2)
scp -i "$env:USERPROFILE\.ssh\oracle_vm" ubuntu@redsystems.top:~/red-speedometer-build-20261108/out/RED-Speedo.apk outputs/RED-Speedo-v0.1.apk; adb install -r outputs\RED-Speedo-v0.1.apk; adb shell monkey -p top.redsystems.speedometer 1; Start-Sleep -Seconds 2; adb shell screencap -p /sdcard/red-speedo.png; adb pull /sdcard/red-speedo.png outputs\RED-Speedo-phone.png; Get-FileHash outputs\RED-Speedo-v0.1.apk -Algorithm SHA256
# Variante v0.2 (com manifest junto):
scp -i "$env:USERPROFILE\.ssh\oracle_vm" red-speedometer/src/top/redsystems/speedometer/MainActivity.java ubuntu@redsystems.top:~/red-speedometer-build-20261108/src/top/redsystems/speedometer/MainActivity.java; scp -i "$env:USERPROFILE\.ssh\oracle_vm" red-speedometer/AndroidManifest.xml ubuntu@redsystems.top:~/red-speedometer-build-20261108/AndroidManifest.xml; ssh -i "$env:USERPROFILE\.ssh\oracle_vm" -o BatchMode=yes ubuntu@redsystems.top 'cd ~/red-speedometer-build-20261108 && python3 build_apk.py'
scp -i "$env:USERPROFILE\.ssh\oracle_vm" ubuntu@redsystems.top:~/red-speedometer-build-20261108/out/RED-Speedo.apk outputs/RED-Speedo-v0.2.apk; adb install -r outputs\RED-Speedo-v0.2.apk; adb shell monkey -p top.redsystems.speedometer 1; Start-Sleep -Seconds 2; adb shell screencap -p /sdcard/red-speedo.png; adb pull /sdcard/red-speedo.png outputs\RED-Speedo-phone.png; Get-FileHash outputs\RED-Speedo-v0.2.apk -Algorithm SHA256
# Resultado v0.2: install Success; SHA-256 BDAFE51E84AC3E2C2A705F154F77F1F749D46E093FD6100B34F6F902629EA8A4
```

**Falha de build registrada (23:44:45 UTC) — erro de compilação Java:**

```powershell
scp -i C:\Users\ronal\.ssh\oracle_vm red-speedometer\src\top\redsystems\speedometer\MainActivity.java ubuntu@redsystems.top:/home/ubuntu/red-speedometer-build-20261108/src/top/redsystems/speedometer/MainActivity.java; scp -i C:\Users\ronal\.ssh\oracle_vm red-speedometer\AndroidManifest.xml ubuntu@redsystems.top:/home/ubuntu/red-speedometer-build-20261108/AndroidManifest.xml; scp -i C:\Users\ronal\.ssh\oracle_vm red-speedometer\build_apk.py ubuntu@redsystems.top:/home/ubuntu/red-speedometer-build-20261108/build_apk.py; scp -r -i C:\Users\ronal\.ssh\oracle_vm red-speedometer\res\font ubuntu@redsystems.top:/home/ubuntu/red-speedometer-build-20261108/res/; scp -i C:\Users\ronal\.ssh\oracle_vm red-speedometer\res\drawable\red_garage.xml ubuntu@redsystems.top:/home/ubuntu/red-speedometer-build-20261108/res/drawable/red_garage.xml; ssh -i C:\Users\ronal\.ssh\oracle_vm -o BatchMode=yes ubuntu@redsystems.top "cd /home/ubuntu/red-speedometer-build-20261108 && python3 build_apk.py"
# Resultado: exit_code 1 —
# /home/ubuntu/red-speedometer-build-20261108/src/top/redsystems/speedometer/MainActivity.java:141: error: incompatible types: possible lossy conversion from double to float
#   private void bar(Canvas c,float x,float y,float width,double amount,double max){...rect.set(x,y,x+width*Math.min(1,amount/max),y+4);...}
# 1 error / CalledProcessError: javac ... returned non-zero exit status 1.
```

**Unificação com a ponte / renomeação para RED Garage (a partir de ~00:30 UTC 09/11):**

```powershell
# Download do APK já unificado (nome muda de RED-Speedo.apk para RED-Garage.apk) + install no novo pacote
if(Test-Path -LiteralPath 'out\RED-Garage.apk'){throw 'Destination already exists.'}; scp -i "$env:USERPROFILE/.ssh/oracle_vm" ubuntu@redsystems.top:/home/ubuntu/red-speedometer-build-20261108/out/RED-Garage.apk out\RED-Garage.apk; adb install -r out\RED-Garage.apk; adb shell dumpsys package top.redsystems.athlonbridge | Select-String 'versionName|versionCode|lastUpdateTime'
# Remoção do pacote antigo:
adb uninstall top.redsystems.speedometer; adb shell pm list packages | Select-String 'top.redsystems.(athlonbridge|speedometer)'; adb shell monkey -p top.redsystems.athlonbridge 1; Start-Sleep -Seconds 1; adb shell dumpsys activity activities | Select-String 'topResumedActivity=' | Select-Object -First 1; adb shell screencap -p /sdcard/red-garage-final.png; adb pull /sdcard/red-garage-final.png out\red-garage-final.png; adb shell rm /sdcard/red-garage-final.png
# Abertura explícita da activity unificada:
adb shell am start -W -n top.redsystems.athlonbridge/top.redsystems.speedometer.MainActivity; Start-Sleep -Seconds 1; adb shell dumpsys activity activities | Select-String 'topResumedActivity=' | Select-Object -First 1; adb shell screencap -p /sdcard/red-garage-final-dashboard.png; adb pull /sdcard/red-garage-final-dashboard.png out\red-garage-final-dashboard.png; adb shell rm /sdcard/red-garage-final-dashboard.png
```

**Staging com backup antes de cada versão 0.14/0.15/0.16 (padrão literal, 3 vezes — exemplo 0.14):**

```powershell
ssh -i "$env:USERPROFILE/.ssh/oracle_vm" -o BatchMode=yes ubuntu@redsystems.top 'set -eu; root=/home/ubuntu/red-speedometer-build-20261108; stage=/tmp/redgarage-0.14; backup="$root/backups/RED-Garage-0.13.apk"; test ! -e "$stage"; mkdir "$stage"; test ! -e "$backup"; cp -p "$root/out/RED-Garage.apk" "$backup"'; scp -i "$env:USERPROFILE/.ssh/oracle_vm" src\top\redsystems\speedometer\MainActivity.java AndroidManifest.xml README.md ubuntu@redsystems.top:/tmp/redgarage-0.14/; ssh -i "$env:USERPROFILE/.ssh/oracle_vm" -o BatchMode=yes ubuntu@redsystems.top 'set -eu; root=/home/ubuntu/red-speedometer-build-20261108; cp -p /tmp/redgarage-0.14/MainActivity.java "$root/src/top/redsystems/speedometer/MainActivity.java"; cp -p /tmp/redgarage-0.14/AndroidManifest.xml /tmp/redgarage-0.14/README.md "$root/"; cd "$root"; python3 build_apk.py'
# Arquivamento local do APK anterior antes de baixar o novo (padrão 0.13→0.14→0.15→0.16):
$old='out\RED-Garage.apk'; $archive='out\RED-Garage-0.13.apk'; if((Test-Path -LiteralPath $old) -and !(Test-Path -LiteralPath $archive)){Move-Item -LiteralPath $old -Destination $archive}; if(Test-Path -LiteralPath $old){throw 'V14 destination exists unexpectedly.'}; scp -i "$env:USERPROFILE/.ssh/oracle_vm" ubuntu@redsystems.top:/home/ubuntu/red-speedometer-build-20261108/out/RED-Garage.apk $old; adb install -r $old; adb shell dumpsys package top.redsystems.athlonbridge | Select-String 'versionCode|versionName|lastUpdateTime'
```

**Bump de versão no fim da sessão (exemplo literal, 0.18→0.19):**

```powershell
(Get-Content red-speedometer/AndroidManifest.xml -Raw).Replace('android:versionCode="18" android:versionName="0.18"','android:versionCode="19" android:versionName="0.19"') | Set-Content red-speedometer/AndroidManifest.xml -NoNewline; ssh -i C:\Users\ronal\.ssh\oracle_vm ubuntu@redsystems.top "mkdir -p /home/ubuntu/red-speedometer-build-20261108/res/drawable-nodpi"; scp -i C:\Users\ronal\.ssh\oracle_vm red-speedometer/src/top/redsystems/speedometer/MainActivity.java ubuntu@redsystems.top:/home/ubuntu/red-speedometer-build-20261108/src/top/redsystems/speedometer/MainActivity.java; scp -i C:\Users\ronal\.ssh\oracle_vm [TRUNCADO — o comando continua com AndroidManifest.xml e o ssh de build, mas a linha foi cortada no limite de 600 chars do índice; o padrão é o mesmo dos demais: scp manifest + ssh 'cd /home/ubuntu/red-speedometer-build-20261108 && python3 build_apk.py']
```

**Marcos de versão confirmados na sessão 08/11 (via dumpsys/manifest):** v0.1 (`top.redsystems.speedometer`, `RED-Speedo.apk`) → v0.2 → v0.3 → v0.4 (versionCode 4, minSdk 26) → v0.5 → v0.6 → v0.13 → v0.14 → v0.15 → v0.16 → … → v0.22 → v0.23 → v0.24 → v0.25 → v0.26 → v0.27 → v0.28 → **v0.29 (versionCode 29, pacote `top.redsystems.athlonbridge`, minSdk 31, targetSdk 34)** — estado final às 02:57 UTC, verificado com screenshots de animação de ignição (`red-garage-keyon-*.png`). O momento exato da mudança de minSdk 26→31 e do salto de versão 0.6→0.13 não foi isolado nesta extração (NÃO CONFIRMADO o comando exato dessas duas transições).

**Documentos gerados/citados na sessão:** `outputs\RED_Garage_entrega.md`, `outputs\RED_Ponte_v012_compacta.md`, `outputs\Athlon_cliente_status_2026-11-02.md`, `outputs\Inspecao_Athlon_FAN160.md`, `work\build_research_reference.py`, `work\build_reference_v04.py`, `work\build_base_v03.py`.

## 2. Sessão 09/11 — ciclo scp → VM → build → APK → adb install (v0.29 → v0.67)

**Diretórios de trabalho:** `C:\Users\ronal\Documents\Codex\2026-10-31\oi` (75 cmds) e `...\oi\red-speedometer` (354 cmds).
**Totais na sessão:** 29 invocações de `python3 build_apk.py` na VM; 28 `adb install -r`.
**Pacote durante toda a sessão:** `top.redsystems.athlonbridge` (minSdk 31, targetSdk 34).

### 2.1 Pedidos do usuário (ordem, só os ligados a build/deploy)

- `03:00:49 UTC` — "deve durar 3 segundos. o km deve subir de 0 até 999, descer até 0 e na mesma escala o rpm começa em 0, vai ate os 12k e volta a zero. tudo isso dentro dos 3 segundos. seria legal uma mini engrenagem que abre um pequeno popup, dai la tem o switch do modo demo, switch pra desligar a animação inicial... nao precisa ter o nome da fonte dos numeros, viadagem"
- `03:10:59 UTC` — "vamos adicionar na engrenagem um seletor de foto de capa, ajuste de posição da foto (ja com a proporção correta do app), a opacidade (com um mostrador em tempo real de como fica, dai o caba salva. remover papel de parede, etc"
- `22:37:23 UTC` — "bora lançar a primeira att. gesto pra direita/esquerda troca só a fonte, gesto pra cima/baixo troca o estilo. entendeu? várias fontes, varios estilos cada um. coloque mais estilos, mais fontes, mais efeitos, animações nos números dos km/h. você sabe como fazer, é só fazer"
- `22:49:46 UTC` — "cara, meu app num atualiza sozinho não, nem aparece nada. acho que tu deve colocar no menu, na engrenagem. prepara um 0.66 corrigido, sem falhar a att, daí já implementa isso na nova 0.67 que eu vou testar se instala. quero um 0.66 corrigido de atualizações porém sem o update das fontes ainda"

### 2.2 O ciclo canônico (repetido 29 vezes) — comandos literais do primeiro ciclo (v0.30)

```powershell
# 03:01:53 UTC — estado inicial: manifest 29/0.29 (lido)
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="top.redsystems.athlonbridge" android:versionCode="29" android:versionName="0.29">

# 03:05:36 UTC — PASSO 1: bump manual de versão no PC
(Get-Content red-speedometer/AndroidManifest.xml -Raw).Replace('versionCode="29" android:versionName="0.29"','versionCode="30" android:versionName="0.30"') | Set-Content -NoNewline red-speedometer/AndroidManifest.xml
rg -n "speedFontNames|drawDemoSwitch|Fonte:|FONTE|versionCode|versionName|demoMode=" red-speedometer/src/top/redsystems/speedometer/MainActivity.java red-speedometer/AndroidManifest.xml
# Resultado: manifest agora 30/0.30 (confirmado pelo rg)

# 03:05:42 UTC — PASSO 2: scp da fonte para a VM + build na VM
$key='C:\Users\ronal\.ssh\oracle_vm'; scp -i $key 'red-speedometer/src/top/redsystems/speedometer/MainActivity.java' ubuntu@redsystems.top:/home/ubuntu/red-speedometer-build-20261108/src/top/redsystems/speedometer/MainActivity.java; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; scp -i $key 'red-speedometer/AndroidManifest.xml' ubuntu@redsystems.top:/home/ubuntu/red-speedometer-build-20261108/AndroidManifest.xml; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; ssh -i $key ubuntu@redsystems.top 'cd /home/ubuntu/red-speedometer-build-20261108 && python3 build_apk.py'
# Resultado: 10,3 s, saída vazia (yield; build continuou em background — duração real ~54 s, verificado em outro item da sessão: exit_code 0, "Verifies / Verified using v3 scheme: true / Number of signers: 1 / APK: /home/ubuntu/red-speedometer-build-20261108/out/RED-Garage.apk")

# 03:06:44 UTC — PASSO 3: scp do APK de volta + adb install + verificação
$key='C:\Users\ronal\.ssh\oracle_vm'; scp -i $key ubuntu@redsystems.top:/home/ubuntu/red-speedometer-build-20261108/out/RED-Garage.apk red-speedometer/out/RED-Garage.apk; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; adb devices; adb install -r red-speedometer/out/RED-Garage.apk; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; adb shell dumpsys package top.redsystems.athlonbridge | Select-String 'versionName|versionCode'
# Resultado: exit_code 0 — "List of devices attached / 192.168.1.115:5555 device / Performing Streamed Install / Success / versionCode=30 minSdk=31 targetSdk=34 / versionName=0.30"

# 03:06:54 UTC — PASSO 4: verificação visual (abrir + screenshot)
adb shell am force-stop top.redsystems.athlonbridge; adb shell monkey -p top.redsystems.athlonbridge 1; Start-Sleep -Milliseconds 650; adb shell screencap -p /sdcard/garage-start.png; adb pull /sdcard/garage-start.png red-speedometer/out/garage-start.png
# Resultado: "Events injected: 1 ... /sdcard/garage-start.png: 1 file pulled, 0 skipped. 5.3 MB/s (448201 bytes in 0.081s)"
```

Variantes do mesmo ciclo registradas na sessão (mesma estrutura, arquivos extras conforme a mudança):

```powershell
# v0.31 — mesmo ciclo (bump 30→31, scp MainActivity+manifest, build, download+install)
# v0.32 — bump 31→32; o comando de bump+upload veio combinado numa só chamada:
(Get-Content red-speedometer/AndroidManifest.xml -Raw).Replace('versionCode="31" android:versionName="0.31"','versionCode="32" android:versionName="0.32"') | Set-Content -NoNewline red-speedometer/AndroidManifest.xml; $key='C:\Users\ronal\.ssh\oracle_vm'; scp -i $key 'red-speedometer/src/top/redsystems/speedometer/MainActivity.java' ubuntu@redsystems.top:/home/ubuntu/red-speedometer-build-20261108/src/top/redsystems/speedometer/MainActivity.java; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; scp -i $key 'red-speedometer/AndroidManifest.xml' ubuntu@redsystems.top:/home/ubuntu/red-speedometer-build-20261108/AndroidManifest.xml; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; ssh -i $key ubuntu@redsystems.top 'cd /home/ubuntu/red-speedometer-build-20261108 && python3 build_apk.py'
# [TRUNCADO no índice — o restante segue o padrão acima; o download+install de v0.32 confirmou "Success / versionCode=32 / versionName=0.32"]

# v0.38 — upload incluiu as fontes (res/font/*):
(Get-Content red-speedometer/AndroidManifest.xml -Raw).Replace('versionCode="37" android:versionName="0.37"','versionCode="38" android:versionName="0.38"') | Set-Content -NoNewline red-speedometer/AndroidManifest.xml; $key='C:\Users\ronal\.ssh\oracle_vm'; scp -i $key red-speedometer/res/font/* ubuntu@redsystems.top:/home/ubuntu/red-speedometer-build-20261108/res/font/; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; scp -i $key 'red-speedometer/src/top/redsystems/speedometer/MainActivity.java' ubuntu@redsystems.top:/home/ubuntu/red-speedometer-build-20261108/src/top/redsystems/speedometer/MainActivity.java; [continua com manifest + ssh build, mesmo padrão]
# Resultado v0.38: install Success, versionCode=38, versionName=0.38

# v0.67 (22:44:39 UTC) — upload incluiu 6 fontes TTF novas:
$key='C:\Users\ronal\.ssh\oracle_vm'; $remote='ubuntu@redsystems.top:/home/ubuntu/red-speedometer-build-20261108'; scp -i $key AndroidManifest.xml "$remote/AndroidManifest.xml"; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; scp -i $key src/top/redsystems/speedometer/MainActivity.java "$remote/src/top/redsystems/speedometer/MainActivity.java"; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; scp -i $key res/font/electrolize_regular.ttf res/font/tektur_variable.ttf res/font/bruno_ace_regular.ttf res/font/aldrich_regular.ttf res/font/quantico_bold.ttf res/font/russo_one_regular.ttf "$remote/res/font/"; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; ssh -i $key ubuntu@redsystems.top 'cd /home/ubuntu/red-speedometer-build-20261108 && python3 build_apk.py'
# Resultado: 10,2 s, saída vazia (yield; build em background)
```

### 2.3 Progressão de versões na sessão 09/11 (todas confirmadas na sessão)

| Versões | Como o bump foi feito | Evidência |
|---|---|---|
| 0.29 → 0.30 → … → 0.38 | PowerShell `.Replace('versionCode="N" android:versionName="0.N"', 'versionCode="N+1" ...')` + `Set-Content -NoNewline` | Comandos literais (ex.: 29→30 às 03:05:36 UTC) |
| 0.38 → 0.39 | Mesmo `.Replace`, sem o prefixo `red-speedometer/` (cwd já era `red-speedometer`) | `(Get-Content AndroidManifest.xml -Raw).Replace('android:versionCode="38" android:versionName="0.38"','android:versionCode="39" android:versionName="0.39"') \| Set-Content AndroidManifest.xml -NoNewline` |
| 0.39 → 0.40 → … → 0.60 | `tools.apply_patch` no `AndroidManifest.xml` (patch `*** Begin Patch / *** Update File: ... / -<manifest ... N ... / +<manifest ... N+1 ... / *** End Patch`) | Patches registrados (ex.: 39→40 às 04:13:33 UTC; 59→60 às 11:25:00 UTC) |
| 0.60 → 0.61 → … → 0.65 | PowerShell `.Replace` novamente | Ex.: 60→61, 64→65 (comandos literais) |
| 0.65 → 0.66 → 0.67 | `tools.apply_patch` | Patches registrados (65→66 às 14:41:59 UTC; 66→67 às 21:48:19 UTC) |
| 0.66 com code 68 (base OTA) | Python: `man.replace('android:versionCode="67" android:versionName="0.67"','android:versionCode="68" android:versionName="0.66"')` sobre cópia em `out/ota-base-source/` | Ver §2.5 |
| 0.67 com code 69 (final) | Patch no manifest principal (67→69, para ficar acima do code 68 da base 0.66 e o OTA detectar a atualização) | Publicado como 0.67 (69) às 22:59:19/22:59:37 UTC |

Instalações confirmadas por `dumpsys` (todas `Success`): v0.30, v0.31, v0.32, v0.33, v0.34, v0.35, v0.36, v0.37, v0.38, v0.66 (66), v0.67 (67, depois republicada como 69).

### 2.4 Desvio: engenharia reversa do APK original da Athlon (04:27–04:42 UTC)

```powershell
# 04:27 UTC — baixar o APK original instalado no Poco
adb shell pm path com.athlonracing.ecucontrol; Get-Command jadx,apktool,java -ErrorAction SilentlyContinue | Select-Object Name,Source
adb pull /data/app/~~QmOwVUB491MbUEBjuspRQw==/com.athlonracing.ecucontrol-wBX1ZypqWULynd77daN56g==/base.apk out/Athlon_original.apk; Get-Command jadx,apktool,7z,java -ErrorAction SilentlyContinue | Select-Object Name,Source; python -c "import importlib.util; print('androguard', bool(importlib.util.find_spec('androguard')))"
# Resultado: "/data/app/.../base.apk:" (caminho confirmado; pull executado)

# 04:34–04:35 UTC — tentativa de build remoto da ponte (FALHOU)
# Saídas registradas: exit_code 1; "/home/ubuntu/android-bridge/build/setup_sdk.py /home/ubuntu/android-bridge/build/build_remote.py"
# e: "bash: line 6: warning: here-document at line 1 delimited by end-of-file (wanted `PY')"
# (comando exato do heredoc não foi preservado de forma legível no índice — NÃO CONFIRMADO o texto literal completo dessa tentativa)
```

### 2.5 Fase OTA (21:25–23:11 UTC) — servidor + publicação + teste da atualização

```powershell
# 21:53:24 UTC — subir o servidor OTA novo e reiniciar o serviço na VM (cwd: red-speedometer)
$key='C:\Users\ronal\.ssh\oracle_vm'; scp -i $key out/athlon-server.py ubuntu@redsystems.top:/home/ubuntu/athlon-client/server.ota.new.py; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; ssh -i $key ubuntu@redsystems.top 'python3 -m py_compile /home/ubuntu/athlon-client/server.ota.new.py && test ! -e /home/ubuntu/athlon-client/server.py.before-ota-20261109 && cp -p /home/ubuntu/athlon-client/server.py /home/ubuntu/athlon-client/server.py.before-ota-20261109 && mv -f /home/ubuntu/athlon-client/server.ota.new.py /home/ubuntu/athlon-client/server.py && sudo systemctl restart red-athlon.service && sudo systemctl is-active red-athlon.service'
# Resultado: "active"

# 21:53:36 UTC — publicar 0.66 via OTA
& .\ota\publish-ota.ps1 -ReleaseNotes 'Atualizador OTA integrado · melhorias de estabilidade e instalação automática'
# Resultado: "Publicado RED Garage 0.66 (66) / SHA-256: f354ce3bd8b9cd6cced473950fb8932791c8f24c479e0f5b28448e528afbca69"

# 21:53:54 UTC — verificar o manifesto servido e o hash
$manifest=Invoke-RestMethod -Uri 'https://redsystems.top/athlon/RED-Garage-update.json'; $manifest | Select-Object package,versionCode,versionName,apkUrl,sha256,releaseNotes; $dl=Join-Path $env:TEMP 'red-garage-ota-bootstrap.apk'; Invoke-WebRequest -Uri $manifest.apkUrl -OutFile $dl; Get-FileHash $dl -Algorithm SHA256; Get-FileHash out/RED-Garage.apk -Algorithm SHA256; adb devices -l
# Resultado: package top.redsystems.athlonbridge, versionCode 66, versionName 0.66, apkUrl https://redsystems.top/athlon/RED-Garage.apk, sha256 f354ce3b...; hash baixado = hash local; dispositivo 192.168.1.115:42049 (product moonstone_p_global, model 22111317PG)

# 21:54:00 UTC — instalar 0.66 no Poco
adb -s 192.168.1.115:42049 install -r out/RED-Garage.apk; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; adb -s 192.168.1.115:42049 shell dumpsys package top.redsystems.athlonbridge | findstr /i "versionCode versionName"
# Resultado: "Performing Streamed Install / Success / versionCode=66 minSdk=31 targetSdk=34 / versionName=0.66"

# 21:55:35 UTC — subir OtaUpdater.java e rebuild
$key='C:\Users\ronal\.ssh\oracle_vm'; $remote='ubuntu@redsystems.top:/home/ubuntu/red-speedometer-build-20261108'; scp -i $key src/top/redsystems/athlonbridge/OtaUpdater.java "$remote/src/top/redsystems/athlonbridge/OtaUpdater.java"; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; ssh -i $key ubuntu@redsystems.top 'cd /home/ubuntu/red-speedometer-build-20261108 && python3 build_apk.py'
# Resultado: 10,2 s, saída vazia (yield)

# 21:56:35 UTC — baixar APK + republicar OTA (mesma versão 0.66, novo hash)
$key='C:\Users\ronal\.ssh\oracle_vm'; scp -i $key ubuntu@redsystems.top:/home/ubuntu/red-speedometer-build-20261108/out/RED-Garage.apk out/RED-Garage.apk; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; Get-FileHash out/RED-Garage.apk -Algorithm SHA256; & .\ota\publish-ota.ps1 -ReleaseNotes 'OTA automático · atualização validada e pronta para uso'
# Resultado: "Publicado RED Garage 0.66 (66) / SHA-256: c098d2f9a754ca894a6a2fe8104b4f36ccdafe87bd0e088ca5d6fe99e68a2356"

# 21:56:49 UTC — verificar + instalar de novo
$manifest=Invoke-RestMethod -Uri 'https://redsystems.top/athlon/RED-Garage-update.json'; $dl=Join-Path $env:TEMP 'red-garage-ota-final.apk'; Invoke-WebRequest -Uri $manifest.apkUrl -OutFile $dl; Get-FileHash $dl -Algorithm SHA256; adb -s 192.168.1.115:42049 install -r out/RED-Garage.apk; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; adb -s 192.168.1.115:42049 shell dumpsys package top.redsystems.athlonbridge | findstr /i "versionCode versionName"
# Resultado: hash c098d2f9... (baixado = local); "Performing Streamed Install / Success / versionCode=66 / versionName=0.66"

# 22:43:59 UTC — Poco some do adb (antes do build 0.67)
adb devices -l; adb -s 192.168.1.115:42049 shell appops get top.redsystems.athlonbridge REQUEST_INSTALL_PACKAGES
# Resultado: exit_code 1 — "List of devices attached / (vazia) / adb.exe: device '192.168.1.115:42049' not found"

# 22:45:52 UTC — baixar 0.67 + publicar
$key='C:\Users\ronal\.ssh\oracle_vm'; scp -i $key ubuntu@redsystems.top:/home/ubuntu/red-speedometer-build-20261108/out/RED-Garage.apk out/RED-Garage.apk; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; Get-FileHash out/RED-Garage.apk -Algorithm SHA256; & .\ota\publish-ota.ps1 -ReleaseNotes '17 fontes, 21 estilos independentes, efeitos neon animados e rolagem de dígitos'
# Resultado: "Publicado RED Garage 0.67 (67) / SHA-256: 1ef6c8bf4a8874ee1500830e115411607039fb0d2c3e1e72b770e14599a5146c"

# 22:46:07 UTC — checar manifesto x servido (Match True; o exit 1 veio do contador em Python, não da publicação)
$release=Invoke-RestMethod -Uri 'https://redsystems.top/athlon/RED-Garage-update.json'; $dl=Join-Path $env:TEMP 'red-garage-0.67-check.apk'; Invoke-WebRequest -Uri $release.apkUrl -OutFile $dl; $served=(Get-FileHash $dl -Algorithm SHA256).Hash.ToLowerInvariant(); [pscustomobject]@{Version=$release.versionName;Code=$release.versionCode;ManifestHash=$release.sha256;ServedHash=$served;Match=($served -eq $release.sha256)}; adb devices -l; python -c "import re; s=open(r'src/top/redsystems/speedometer/MainActivity.java',encoding='utf-8').read(); names=['speedFonts','speedFontNames','digitFill','digitGlow','digitOutline','digitBlur','digitEffect','digitAnimated','digitRoll','digitStyleNames']; [print(n, len(re.search(r'\b'+n+r'\s*=\s*\{([^}]*)\}',s).group(1).split(','))) for n in names]"
# Resultado: exit_code 1 — "Version: 0.67 / Code: 67 / ManifestHash: 1ef6c8bf4... / ServedHash: 1ef6c8bf4... / Match: True / List of devices attached / (vazia) / Traceback ... AttributeError: 'NoneType' object has no attribute 'group'"
# (o manifesto e o APK servido batiam; falhou só o trecho Python que contava os arrays de fontes/estilos — um dos regex não casou)

# 22:55 UTC — preparar a base 0.66 "corrigida" SEM as fontes novas (python inline)
# Trecho literal preservado (fim do script):
s=re.sub(r'speedFonts\[1[1-6]\]=.*?;','',s)
out=root/'out/ota-base-source'
out.mkdir(parents=True,exist_ok=True)
(out/'MainActivity.java').write_text(s,encoding='utf-8')
man=(root/'AndroidManifest.xml').read_text(encoding='utf-8')
man=man.replace('android:versionCode="67" android:versionName="0.67"','android:versionCode="68" android:versionName="0.66"')
(out/'AndroidManifest.xml').write_text(man,encoding='utf-8')
print('base source prepared; typefaces=',s.count('new Typeface[11]'))
# Resultado: "base source prepared; typefaces= 1"
# [INÍCIO DO SCRIPT TRUNCADO no índice — a parte inicial (leitura do MainActivity e remoção das fontes 11–16) não foi reproduzida aqui por estar cortada; o efeito registrado é o acima.]

# 22:55:57 UTC — clonar o diretório de build para a base e compilar nela
$key=Join-Path $env:USERPROFILE '.ssh\oracle_vm'; ssh -i $key ubuntu@redsystems.top "rm -rf /home/ubuntu/red-speedometer-build-20261108-base && cp -a /home/ubuntu/red-speedometer-build-20261108 /home/ubuntu/red-speedometer-build-20261108-base"; if($LASTEXITCODE -ne 0){throw 'base clone failed'}; scp -i $key out/ota-base-source/MainActivity.java ubuntu@redsystems.top:/home/ubuntu/red-speedometer-build-20261108-base/src/top/redsystems/speedometer/MainActivity.java; if($LASTEXITCODE -ne 0){throw 'base MainActivity upload failed'}; scp -i $key out/ota-base-source/AndroidManifest.xml ubuntu@redsystems.top:/home/ubuntu/red-speedometer-build-20261108-base/AndroidManifest.xml; if($LASTEXITCODE -ne 0){throw 'base manifest upload failed'}; ssh -i $key ubuntu@redsystems.top "cd /home/ubuntu/red-speedometer-build-20261108-base && python3 build_apk.py"
# Resultado: 10,2 s, saída vazia (yield)

# 22:57:02 UTC — checar se o build da base terminou
ssh -i "$env:USERPROFILE\.ssh\oracle_vm" ubuntu@redsystems.top "ps -eo pid,etime,cmd | grep -E 'build_apk|javac|aapt2|apksigner|zipalign' | grep -v grep; ls -l --time-style=long-iso /home/ubuntu/red-speedometer-build-20261108-base/out/RED-Garage.apk 2>/dev/null"
# Resultado: nenhum processo de build rodando; "-rw-rw-r-- 1 ubuntu ubuntu 2177559 2026-11-09 19:57 /home/ubuntu/red-speedometer-build-20261108-base/out/RED-Garage.apk"

# 22:57:13 UTC — baixar a base 0.66 corrigida
$key=Join-Path $env:USERPROFILE '.ssh\oracle_vm'; scp -i $key ubuntu@redsystems.top:/home/ubuntu/red-speedometer-build-20261108-base/out/RED-Garage.apk out/RED-Garage-0.66-corrigido.apk; if($LASTEXITCODE -ne 0){throw 'Download base APK failed'}; (Get-FileHash out/RED-Garage-0.66-corrigido.apk -Algorithm SHA256).Hash; adb devices -l
# Resultado: SHA FA68778ADF10411C3DD5088ABA84C56C3483CCDCAC98420352703CCB757B717B; "List of devices attached" (vazia — Poco desconectado)

# 22:57:24 UTC — rebuild do 0.67 principal (só o manifest foi reenviado)
$key=Join-Path $env:USERPROFILE '.ssh\oracle_vm'; scp -i $key AndroidManifest.xml ubuntu@redsystems.top:/home/ubuntu/red-speedometer-build-20261108/AndroidManifest.xml; if($LASTEXITCODE -ne 0){throw 'Manifest upload failed'}; ssh -i $key ubuntu@redsystems.top "cd /home/ubuntu/red-speedometer-build-20261108 && python3 build_apk.py"
# Resultado: 10,2 s, saída vazia (yield)

# 22:58:07 UTC — checar o build do 0.67
ssh -i "$env:USERPROFILE\.ssh\oracle_vm" ubuntu@redsystems.top "ps -eo pid,etime,cmd | grep -E 'build_apk|javac|aapt2|apksigner|zipalign' | grep -v grep; ls -l --time-style=long-iso /home/ubuntu/red-speedometer-build-20261108/out/RED-Garage.apk"
# Resultado: "980323 00:45 python3 build_apk.py / 980472 00:03 /home/ubuntu/athlon-android-build/sdk/android-15/aapt2 compile --dir /home/ubuntu/red-speedometer-build-20261108/res -o /home/ubuntu/red-speedometer-build-20261108/out/resources.zip / -rw-rw-r-- 1 ubuntu ubuntu 2173463 2026-11-09 19:45 /home/ubuntu/red-speedometer-build-20261108/out/RED-Garage.apk" (build ainda rodando; APK listado era o anterior)

# 22:58:39 UTC — baixar o 0.67 novo + baixar o server.py da VM
$key=Join-Path $env:USERPROFILE '.ssh\oracle_vm'; scp -i $key ubuntu@redsystems.top:/home/ubuntu/red-speedometer-build-20261108/out/RED-Garage.apk out/RED-Garage-0.67-ota.apk; if($LASTEXITCODE -ne 0){throw 'Download 0.67 failed'}; scp -i $key ubuntu@redsystems.top:/home/ubuntu/athlon-client/server.py out/athlon-server.py; if($LASTEXITCODE -ne 0){throw 'Download server.py failed'}; (Get-FileHash out/RED-Garage-0.67-ota.apk -Algorithm SHA256).Hash; ssh -i $key ubuntu@redsystems.top "systemctl is-active red-athlon.service"
# Resultado: SHA 014B63EC57F12604B70EE24F9946A50D6833325E61586CD862956EEA40FE94F8; "active"

# 22:58:58 UTC — patch no server.py (rota /RED-Garage-0.66.apk) + upload de tudo + restart (FALHOU o restart)
@'
from pathlib import Path
p=Path('out/athlon-server.py')
s=p.read_text(encoding='utf-8')
needle="        if path == '/RED-Garage.apk' and (PUBLIC/'RED-Garage.apk').exists():\n            return self.reply(200, (PUBLIC/'RED-Garage.apk').read_bytes(), 'application/vnd.android.package-archive')\n"
insert=needle+"        if path == '/RED-Garage-0.66.apk' and (PUBLIC/'RED-Garage-0.66.apk').exists():\n            return self.reply(200, (PUBLIC/'RED-Garage-0.66.apk').read_bytes(), 'application/vnd.android.package-archive')\n"
if needle not in s: raise SystemExit('route anchor not found')
p.write_text(s.replace(needle,insert,1),encoding='utf-8')
'@ | python -; if($LASTEXITCODE -ne 0){throw 'route patch failed'}; $key=Join-Path $env:USERPROFILE '.ssh\oracle_vm'; scp -i $key out/athlon-server.py ubuntu@redsystems.top:/home/ubuntu/athlon-client/server.py.new; if($LASTEXITCODE -ne 0){throw 'server upload failed'}; scp -i $key out/RED-Garage-0.66-corrigido.apk ubuntu@redsystems.top:/home/ubuntu/athlon-client/public/RED-Garage-0.66.apk.new; if($LASTEXITCODE -ne 0){throw 'base upload failed'}; scp -i $key out/RED-Garage-0.67-ota.apk ubuntu@redsystems.top:/home/ubuntu/athlon-client/public/RED-Garage.apk.new; if($LASTEXITCODE -ne 0){throw 'latest upload failed'}; ssh -i $key ubuntu@redsystems.top "cp -p /home/ubuntu/athlon-client/server.py /home/ubuntu/athlon-client/server.py.bak-20261109-ota && mv /home/ubuntu/athlon-client/server.py.new /home/ubuntu/athlon-client/server.py && mv /home/ubuntu/athlon-client/public/RED-Garage-0.66.apk.new /home/ubuntu/athlon-client/public/RED-Garage-0.66.apk && mv /home/ubuntu/athlon-client/public/RED-Garage.apk.new /home/ubuntu/athlon-client/public/RED-Garage.apk && systemctl restart red-athlon.service && systemctl is-active red-athlon.service"
# Resultado: "Failed to restart red-athlon.service: Interactive authentication required. / See system logs and 'systemctl status red-athlon.service' for details."
# (o restart sem sudo falhou; os arquivos .new já tinham sido movidos para o lugar antes do restart falhar)

# 22:59:19 UTC — publicar OTA (ATENÇÃO: out/RED-Garage.apk ainda era o 0.67 antigo!) + restart com sudo
& .\ota\publish-ota.ps1 -ReleaseNotes 'Atualização OTA mais visível na engrenagem; botão Verificar ignora o intervalo automático. Inclui 17 fontes, 21 estilos e animações de velocidade.'; if($LASTEXITCODE -ne 0){throw 'OTA publish failed'}; ssh -i "$env:USERPROFILE\.ssh\oracle_vm" ubuntu@redsystems.top "sudo -n systemctl restart red-athlon.service"
# Resultado: "Publicado RED Garage 0.67 (69) / SHA-256: 1ef6c8bf4a8874ee1500830e115411607039fb0d2c3e1e72b770e14599a5146c"
# (hash 1ef6c8bf4 = o 0.67 (67) antigo, não o 014b63ec — o publish leu o out/RED-Garage.apk desatualizado)

# 22:59:37 UTC — corrigir: copiar o 0.67 novo por cima e republicar
Copy-Item -LiteralPath out/RED-Garage-0.67-ota.apk -Destination out/RED-Garage.apk -Force; & .\ota\publish-ota.ps1 -ReleaseNotes 'OTA corrigida: verificação manual e estado visível na engrenagem; atualização 0.67 com 17 fontes, 21 estilos e animações.'; if($LASTEXITCODE -ne 0){throw 'OTA republish failed'}; ssh -i "$env:USERPROFILE\.ssh\oracle_vm" ubuntu@redsystems.top "systemctl is-active red-athlon.service; cat /home/ubuntu/athlon-client/public/RED-Garage-update.json; ls -l /home/ubuntu/athlon-client/public/RED-Garage-0.66.apk"
# Resultado: "Publicado RED Garage 0.67 (69) / SHA-256: 014b63ec57f12604b70ee24f9946a50d6833325e61586cd862956eea40fe94f8 / active / { "package": "top.redsystems.athlonbridge", "versionCode": 69, "versionName": "0.67", "apkUrl": "https://redsystems.top/athlon/RED-Garage.apk", "sha256": "014b63ec57f12604b70ee24f9946a50d6833325e61586cd862956eea40fe94f8", "releaseNotes": "OTA corrigida: verificação manual e estado visível na engrenagem; atualização 0.67 com 17 fontes, 21 estilos e animações." } / -rw-rw-r-- 1 ubuntu ubuntu 2177559 Nov  9 19:59 /home/ubuntu/athlon-client/public/RED-Garage-0.66.apk"

# 22:59:58 UTC — remover as 6 fontes novas da base e rebuildar a base (para a 0.66 ficar sem elas de verdade)
$key=Join-Path $env:USERPROFILE '.ssh\oracle_vm'; ssh -i $key ubuntu@redsystems.top "cd /home/ubuntu/red-speedometer-build-20261108-base && rm -f res/font/electrolize_regular.ttf res/font/tektur_variable.ttf res/font/bruno_ace_regular.ttf res/font/aldrich_regular.ttf res/font/quantico_bold.ttf res/font/russo_one_regular.ttf && python3 build_apk.py"
# Resultado: 10,2 s, saída vazia (yield)

# 23:00:13 UTC — checagem HEAD das URLs publicadas
$urls=@('https://redsystems.top/athlon/RED-Garage-update.json','https://redsystems.top/athlon/RED-Garage-0.66.apk','https://redsystems.top/athlon/RED-Garage.apk'); foreach($u in $urls){try{$r=Invoke-WebRequest -Uri $u -Method Head -UseBasicParsing; "$($r.StatusCode) $u $($r.Headers['Content-Type']) $($r.Headers['Content-Length'])"}catch{"ERROR $u $($_.Exception.Message)"}}
# Resultado: "ERROR ... 501 (Unsupported method ('HEAD'))" nas 3 URLs (o servidor não suporta HEAD — não é erro dos arquivos)

# 23:03:33–23:11:31 UTC — tentativas de reconectar o Poco (todas sem sucesso)
adb devices -l; adb mdns services
where.exe adb; adb version; adb connect 192.168.1.115:42049
adb kill-server; adb start-server; adb mdns services; adb devices -l
adb mdns services; adb devices -l; Test-Connection -ComputerName 192.168.1.115 -Count 1 | Select-Object Address,ResponseTime
@' import socket for port in [39513,42049,5555,37123,37175]:  s=socket.socket();s.settimeout(.5)  try:r=s.connect_ex(('192.168.1.115',port));print(port,r)  finally:s.close() '@ | python -; adb connect 192.168.1.115:5555
Get-PnpDevice -PresentOnly | Where-Object {$_.FriendlyName -match 'Android|Poco|ADB|Xiaomi|MTP'} | Select-Object Status,Class,FriendlyName,InstanceId
adb mdns services; adb devices -l
adb connect 192.168.1.115:37693; adb devices -l
adb connect 192.168.1.115:42049; adb devices -l; ping -n 1 -w 1000 192.168.1.115
@' import socket for port in (37693,42049,5555):  try:   with socket.create_connection(('192.168.1.115',port),timeout=2): print(port,'OPEN')  except Exception as e: print(port,type(e).__name__,str(e)) '@ | python -; adb mdns services
# Resultado: "37693 TimeoutError timed out" e demais tentativas sem dispositivo. Mensagem final do assistente na sessão: "0.67 completa está publicada para esse teste OTA... Não consegui testar a instalação no Poco: ele não apareceu conectado ao adb".
```

**Estado final da sessão 09/11:** 0.67 (code 69, SHA `014b63ec…`) publicada em `https://redsystems.top/athlon/RED-Garage.apk` + manifesto `RED-Garage-update.json`; base 0.66 (code 68, SHA `fa68778a…`) em `RED-Garage-0.66.apk`; instalação no Poco **não** testada (dispositivo offline desde 22:44 UTC).

## 3. Sessão 12/11 — staging `/tmp/garage-modules-stage` (v0.67.24 → v0.67.27)

**Diretório de trabalho de todos os comandos:** `C:\Users\ronal\Documents\Codex\2026-10-31\oi\red-speedometer`.
**Totais na sessão:** 93 exec calls, 58 comandos CMD. **Pacote:** `top.redsystems.garage` (renomeado entre 09/11 e 12/11 — fora do escopo desta extração). Manifest inicial: versionCode 93 / versionName 0.67.24. minSdk 31, targetSdk 34.
**Dispositivo:** `adb -s 192.168.1.113:39329`.

### 3.1 Turno 1 (10:24–10:32 UTC) — botão power, relógio centralizado, engrenagem 2 px

Pedido do usuário (10:24:11 UTC): "o botão power está feio, pesquise SVGs de botões power e copie. coloque a hora pro centro, e arraste a engrenagem 2px pra esquerda, porque a bolinha verde de localização ta pegando nela".

```powershell
# 10:24:38 UTC — estado inicial (manifest 93/0.67.24)
# (leitura do AndroidManifest.xml — versão confirmada pelo conteúdo)

# 10:26:58 UTC — bump 93 → 94 via tools.apply_patch
# *** Begin Patch / *** Update File: red-speedometer/AndroidManifest.xml / <manifest ... android:versionCode="93" android:versionName="0.67.24"> → <manifest ... android:versionCode="94" android:versionName="0.67.25">
# Arquivos criados no turno: res/raw/power_settings_new.svg e res/drawable/power_settings_new.xml (ícone power do Material Symbols, Apache 2.0)

# 10:27:11 UTC — STAGING DEPLOY #1 (criar diretório de staging na VM + scp + build)
$key=Join-Path $env:USERPROFILE '.ssh\oracle_vm'; ssh -i $key ubuntu@redsystems.top "mkdir -p /tmp/garage-modules-stage/res/raw /tmp/garage-modules-stage/res/drawable"; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; scp -i $key AndroidManifest.xml ubuntu@redsystems.top:/tmp/garage-modules-stage/AndroidManifest.xml; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; scp -i $key src/top/redsystems/speedometer/MainActivity.java ubuntu@redsystems.top:/tmp/garage-modules-stage/src/top/redsystems/speedometer/MainActivity.java; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; scp -i $key res/raw/power_settings_new.svg ubuntu@redsystems.top:/tmp/garage-modules-stage/res/raw/power_settings_new.svg; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; scp -i $key res/drawable/power_settings_new.xml ubuntu@redsystems.top:/tmp/garage-modules-stage/res/drawable/power_settings_new.xml; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; ssh -i $key ubuntu@redsystems.top "cd /tmp/garage-modules-stage && python3 build_apk.py"
# Resultado: yield 1000 ms, saída vazia (build em background)

# 10:27:47 UTC — re-enviar MainActivity (correção de getDrawable) + rebuild
$key=Join-Path $env:USERPROFILE '.ssh\oracle_vm'; scp -i $key src/top/redsystems/speedometer/MainActivity.java ubuntu@redsystems.top:/tmp/garage-modules-stage/src/top/redsystems/speedometer/MainActivity.java; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; ssh -i $key ubuntu@redsystems.top "cd /tmp/garage-modules-stage && python3 build_apk.py"
# Resultado: 10,2 s, saída vazia (yield)

# 10:28:36 UTC — verificar se o build terminou (ps)
ssh -i $key ubuntu@redsystems.top "ps -eo pid,etime,cmd | grep -E 'build_apk|aapt2|javac' | grep -v grep; ls -l --time-style=long-iso /tmp/garage-modules-stage/out/RED-Garage.apk"
# Resultado: build rodando (00:50) — "aapt2 compile --dir /tmp/garage-modules-stage/res -o /tmp/garage-modules-stage/out/resources.zip"; APK com mtime 07:09 -03 (ainda o anterior)

# 10:28:54 UTC — baixar APK + publicar OTA
$key=Join-Path $env:USERPROFILE '.ssh\oracle_vm'; scp -i $key ubuntu@redsystems.top:/tmp/garage-modules-stage/out/RED-Garage.apk out/RED-Garage.apk; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; ./ota/publish-ota.ps1 -ReleaseNotes 'Power com ícone vetorial Material Symbols; relógio centralizado; engrenagem afastada 2 px do indicador verde.'
# Resultado: "Publicado RED Garage 0.67.25 (94) / SHA-256: 0ba0a18c626c73d720fea5e1f2b4beb094043f0ab4df350b2c2c2b06c29c9b68"

# 10:29:07 UTC — forçar checagem OTA no Poco + verificar versão instalada
adb -s 192.168.1.113:39329 shell am start -n top.redsystems.garage/top.redsystems.speedometer.MainActivity --ez ota_check_now true; Start-Sleep -Seconds 18; adb -s 192.168.1.113:39329 shell dumpsys activity activities | Select-String 'topResumedActivity='
adb -s 192.168.1.113:39329 logcat -d -s 'RedGarageOTA:*' | Select-Object -Last 20
adb -s 192.168.1.113:39329 shell dumpsys package top.redsystems.garage | Select-String 'versionCode|versionName|lastUpdateTime'
# Resultado: topResumedActivity = ScanActivity (packageinstaller — instalador em execução); logcat: "RedGarageOTA: Verified OTA handed to Android installer 0.67.25 (94)" e "Using system installer fallback for 0.67.25"; dumpsys: versionCode=94, versionName=0.67.25. SUCESSO.

# 10:29:36 UTC — screenshot do Poco
adb -s 192.168.1.113:39329 shell screencap -p /sdcard/garage-scan.png; adb -s 192.168.1.113:39329 pull /sdcard/garage-scan.png $env:TEMP\garage-scan.png
# Resultado: sucesso

# 10:30:10 UTC — bump 94 → 95 via tools.apply_patch (AndroidManifest.xml)
# 10:30:14 UTC — STAGING DEPLOY #2
$key=Join-Path $env:USERPROFILE '.ssh\oracle_vm'; scp -i $key AndroidManifest.xml ubuntu@redsystems.top:/tmp/garage-modules-stage/AndroidManifest.xml; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; scp -i $key res/drawable/power_settings_new.xml ubuntu@redsystems.top:/tmp/garage-modules-stage/res/drawable/power_settings_new.xml; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; ssh -i $key ubuntu@redsystems.top "cd /tmp/garage-modules-stage && python3 build_apk.py"
# Resultado: saída vazia (yield)

# 10:31:11 UTC — ps: build rodando (00:53)
# 10:31:29 UTC — baixar APK + publicar OTA
$key=Join-Path $env:USERPROFILE '.ssh\oracle_vm'; scp -i $key ubuntu@redsystems.top:/tmp/garage-modules-stage/out/RED-Garage.apk out/RED-Garage.apk; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; ./ota/publish-ota.ps1 -ReleaseNotes 'Ícone power vetorial corrigido; hora centralizada e engrenagem afastada do indicador verde.'
# Resultado: "Publicado RED Garage 0.67.26 (95) / SHA-256: 4c53945c7f731e8d298f16a4d0c8c0189fe1b74863d8d98653b8e08babbb8ee8"

# 10:31:44 UTC — forçar checagem OTA + dumpsys
adb -s 192.168.1.113:39329 shell am start -n top.redsystems.garage/top.redsystems.speedometer.MainActivity --ez ota_check_now true; Start-Sleep -Seconds 12; adb -s 192.168.1.113:39329 shell dumpsys package top.redsystems.garage | Select-String 'versionCode|versionName|lastUpdateTime'
# Resultado: versionCode=94, versionName=0.67.25 ainda (instalação em andamento — "InstallInstalling")

# 10:32:07 UTC — segunda verificação (+12 s)
adb -s 192.168.1.113:39329 shell dumpsys package top.redsystems.garage | Select-String 'versionCode|versionName|lastUpdateTime'; adb -s 192.168.1.113:39329 shell dumpsys activity activities | Select-String 'topResumedActivity=' | Select-Object -First 1; adb -s 192.168.1.113:39329 logcat -d -s 'RedGarageOTA:*' | Select-Object -Last 8
# Resultado: versionCode=95, versionName=0.67.26; topResumedActivity = MainActivity; logcat OTA 0.67.26. SUCESSO.
```

### 3.2 Turno 2 (11:26–11:36 UTC) — investigação de telemetria (sem build)

Pedido do usuário (11:26:23 UTC): "toda vez que a athlon desconecta, os dados lá do painel somem, fica só o tps e os ms da ignição. o resto fica tudo com traço".

```powershell
# 11:26:42 UTC — buscar os arquivos de frames/telemetria na VM
ssh -i $key ubuntu@redsystems.top "find /home/ubuntu/athlon-client -maxdepth 3 -type f -name 'frames.ndjson*' -o -name 'descriptor-cache.json'; systemctl --no-pager --type=service | grep -i athlon"
# Resultado: red-athlon.service "loaded active running"

# 11:28–11:36 UTC — duas análises em Python via heredoc sobre ssh em frames.ndjson* (comandos com heredoc — o texto literal completo não foi reproduzido aqui por ser longo; o que está registrado: análise de contagens por tipo de frame e de valores ausentes por campo)
# Resultado: diagnóstico entregue ao usuário; nenhum build/deploy neste turno.
```

### 3.3 Turno 3 (12:52–13:04 UTC) — telemetria local independente da VM + ícone de nuvem

Pedido do usuário (12:52:16 UTC): "eu quero que o painel funcione indiferente da vm, eu quero poder usar a moto sem internet na estrada e ver os dados da moto. e se tiver internet, só sincronizar com a vm. a nuvem só vai indicar se a vm ta online ou não, ela vai ficar verde se tiver online, e se cair a conexão ela fica vermelha. só o icone, não precisa de texto nenhum"

```powershell
# 12:57:52 UTC — confirmação de estado antes do turno (manifest 95/0.67.26)
# (leitura do manifest — versionCode 95 / versionName 0.67.26)

# 13:00:06 UTC — bump 95 → 96 via tools.apply_patch (AndroidManifest.xml)
# Edições do turno: BridgeService.java / MainActivity.java (telemetryFresh, cloudOnline, decodeLiveTelemetry, vm_cloud)
# Arquivos criados: res/drawable/vm_cloud.xml e res/raw/vm_cloud.svg

# 13:00:12 UTC — tentativa de build local no PC (FALHOU — sem javac)
rg -n "vm_cloud|telemetryFresh|cloudOnline" res/drawable/vm_cloud.xml src/top/redsystems/speedometer/MainActivity.java src/top/redsystems/garage/BridgeService.java; python build_apk.py
# Resultado: saída vazia (o python build_apk.py local falhou silenciosamente no yield)

# 13:00:15 UTC — segunda tentativa local (confirma o erro)
python build_apk.py
# Resultado: exit 1 — "FileNotFoundError: [WinError 2] O sistema não pode encontrar o arquivo especificado" (javac)

# 13:00:29 UTC — STAGING DEPLOY #3 (mkdir + scp + build) — ATENÇÃO: SVG no destino errado
$key=Join-Path $env:USERPROFILE '.ssh\oracle_vm'; ssh -i $key ubuntu@redsystems.top "mkdir -p /tmp/garage-modules-stage/src/top/redsystems/garage /tmp/garage-modules-stage/src/top/redsystems/speedometer /tmp/garage-modules-stage/res/drawable /tmp/garage-modules-stage/res/raw"; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; scp -i $key src/top/redsystems/garage/BridgeService.java ubuntu@redsystems.top:/tmp/garage-modules-stage/src/top/redsystems/garage/BridgeService.java; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; scp -i $key src/top/redsystems/speedometer/MainActivity.java ubuntu@redsystems.top:/tmp/garage-modules-stage/src/top/redsystems/speedometer/MainActivity.java; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; scp -i $key AndroidManifest.xml ubuntu@redsystems.top:/tmp/garage-modules-stage/AndroidManifest.xml; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; scp -i $key README.md ubuntu@redsystems.top:/tmp/garage-modules-stage/README.md; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; scp -i $key res/drawable/vm_cloud.xml ubuntu@redsystems.top:/tmp/garage-modules-stage/res/drawable/vm_cloud.xml; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; scp -i $key res/raw/vm_cloud.svg ubuntu@redsystems.top:/tmp/garage-modules-stage/res/drawable/vm_cloud.svg; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; ssh -i $key ubuntu@redsystems.top "cd /tmp/garage-modules-stage && python3 build_apk.py"
# Resultado: saída só com notas de deprecação do javac (yield 30 s)
# ⚠️ O último scp enviou res/raw/vm_cloud.svg para /tmp/garage-modules-stage/res/drawable/ (destino errado — deveria ser res/raw/).

# 13:01:04 UTC — checar o APK (ainda o antigo)
ssh -i $key ubuntu@redsystems.top "ls -l --time-style=long-iso /tmp/garage-modules-stage/out/RED-Garage.apk; ps -eo pid,etime,cmd | grep -E 'build_apk|javac|aapt2' | grep -v grep"
# Resultado: "-rw-rw-r-- 1 ubuntu ubuntu 2190071 2026-11-12 07:31 /tmp/garage-modules-stage/out/RED-Garage.apk" (APK antigo, 0.67.26); build rodando, iniciado 10:00 -03

# 13:01:12 UTC — aguardar o build terminar (loop com pgrep + apksigner)
ssh -i $key ubuntu@redsystems.top "while pgrep -f '^python3 build_apk.py$' >/dev/null; do sleep 2; done; ls -l --time-style=long-iso /tmp/garage-modules-stage/out/RED-Garage.apk; ~/athlon-android-build/sdk/android-15/apksigner verify --verbose /tmp/garage-modules-stage/out/RED-Garage.apk"
# Resultado: APK ainda com mtime 07:31 (não regenerado); "bash: line 1: apksigner: command not found" (apksigner fora do PATH — o caminho completo é ~/athlon-android-build/sdk/android-15/apksigner)

# 13:01:41 UTC — baixar o APK e checar o conteúdo (ainda o velho)
$key=Join-Path $env:USERPROFILE '.ssh\oracle_vm'; scp -i $key ubuntu@redsystems.top:/tmp/garage-modules-stage/out/RED-Garage.apk out/RED-Garage.apk; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; python -c "import zipfile; z=zipfile.ZipFile('out/RED-Garage.apk'); n=z.namelist(); print('entries', len(n)); print('classes.dex', 'classes.dex' in n); print('cloud drawable', [x for x in n if 'vm_cloud' in x])"; ssh -i $key ubuntu@redsystems.top "/home/ubuntu/athlon-android-build/sdk/android-15/aapt2 dump badging /tmp/garage-modules-stage/out/RED-Garage.apk | head -3"; adb devices -l
# Resultado: "entries 36 / classes.dex True / cloud drawable []" (vm_cloud ausente); aapt2: versionCode='95' versionName='0.67.26' (APK velho); "List of devices attached" (vazia)

# 13:02:01 UTC — inspecionar o staging na VM (manifest já 96, APK velho, sem build rodando)
ssh -i $key ubuntu@redsystems.top "stat -c '%y %n' /tmp/garage-modules-stage/AndroidManifest.xml /tmp/garage-modules-stage/out/RED-Garage.apk; pgrep -af 'build_apk|javac|aapt2' || echo no-build-running"
# Resultado: manifest staged 96/0.67.27 (modificado 10:00:36 -03); APK mtime ainda 07:31:20 -03; "no-build-running"

# 13:02:12 UTC — rebuild novamente (SVG ainda no drawable errado)
$key=Join-Path $env:USERPROFILE '.ssh\oracle_vm'; ssh -i $key ubuntu@redsystems.top "cd /tmp/garage-modules-stage && python3 build_apk.py"
# Resultado: saída vazia (yield)

# 13:03:11 UTC — CORREÇÃO: enviar os arquivos nos destinos certos + remover o SVG errado + rebuild
$key=Join-Path $env:USERPROFILE '.ssh\oracle_vm'; scp -i $key res/drawable/vm_cloud.xml ubuntu@redsystems.top:/tmp/garage-modules-stage/res/drawable/vm_cloud.xml; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; scp -i $key res/raw/vm_cloud.svg ubuntu@redsystems.top:/tmp/garage-modules-stage/res/raw/vm_cloud.svg; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; ssh -i $key ubuntu@redsystems.top "rm -f /tmp/garage-modules-stage/res/drawable/vm_cloud.svg; cd /tmp/garage-modules-stage && python3 build_apk.py"
# Resultado: saída vazia (yield)

# 13:04:19 UTC — baixar o APK novo + publicar OTA
$key=Join-Path $env:USERPROFILE '.ssh\oracle_vm'; scp -i $key ubuntu@redsystems.top:/tmp/garage-modules-stage/out/RED-Garage.apk out/RED-Garage.apk; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }; ssh -i $key ubuntu@redsystems.top "/home/ubuntu/athlon-android-build/sdk/android-15/aapt2 dump badging /tmp/garage-modules-stage/out/RED-Garage.apk | head -1"; ssh -i $key ubuntu@redsystems.top "/home/ubuntu/athlon-android-build/sdk/android-15/aapt2 dump resources /tmp/garage-modules-stage/out/RED-Garage.apk | grep -m 1 vm_cloud"; ./ota/publish-ota.ps1 -ReleaseNotes 'Telemetria Athlon local via Bluetooth, independente da VM. Nuvem apenas indica status online/offline; registros sincronizam quando a rede volta.'
# Resultado: aapt2 badging → versionCode='96' versionName='0.67.27'; resources → "resource 0x7f01000c drawable/vm_cloud"; "Publicado RED Garage 0.67.27 (96) / SHA-256: 8080b22a6d0ce7e36d07cc1558b5a86b49db54eec79e1b7e49a45d634b32f0fe"

# 13:04:51 UTC — verificar o manifesto publicado + adb
$manifest=Invoke-RestMethod -Uri 'https://redsystems.top/athlon/RED-Garage-next-update.json'; $manifest | Select-Object package,versionCode,versionName,apkUrl,sha256; adb devices -l
# Resultado: package top.redsystems.garage, versionCode 96, versionName 0.67.27, apkUrl https://redsystems.top/athlon/RED-Garage-next.apk, sha256 8080b22a... (igual ao publicado); "List of devices attached" (vazia)
```

**Estado final da sessão 12/11:** 0.67.27 (96) publicada via OTA; **instalação no Poco NÃO verificada nesta sessão** (`adb devices` vazio às 13:04:51 UTC — o telefone pegaria a atualização na próxima checagem OTA do app).

**Sobre os rebuilds de 13:00:29 e 13:02:12 (NÃO CONFIRMADO a causa):** o APK não foi regenerado após esses dois rebuilds (mtime permaneceu 07:31) e foi regenerado após a correção de 13:03:11 (SVG movido de `res/drawable` para `res/raw`). A hipótese de que o SVG em `res/drawable` quebrou o `aapt2 compile` é plausível, mas **não confirmada**: as saídas de build capturadas mostram só notas de deprecação do javac (yield de 30 s) e nenhum erro do aapt2 foi registrado na sessão.

---

## 4. Fluxo geral confirmado (as 3 sessões)

```
Edição no PC (PowerShell / apply_patch)
        │
        ▼  bump manual de versão no AndroidManifest.xml
        │  (.Replace(...) ou apply_patch — build_apk.py NÃO incrementa)
        ▼
scp -i ~/.ssh/oracle_vm <arquivos alterados> ubuntu@redsystems.top:<dir de build na VM>
        │  08/11: ~/red-speedometer-build-20261108 (upload -r no 1º build)
        │  09/11: ~/red-speedometer-build-20261108 (e -base para a 0.66)
        │  12/11: /tmp/garage-modules-stage (staging limpo, só os arquivos)
        ▼
ssh ... 'cd <dir> && python3 build_apk.py'
        │  javac 17 → d8 --min-api 31 → aapt2 compile/link → zipalign → apksigner
        │  (build leva ~45–60 s; o wrapper do Codex retorna após ~10 s com saída vazia;
        │   confirmar com ps/pgrep ou ls -l do APK; build local no PC é impossível — sem javac)
        ▼
scp -i ~/.ssh/oracle_vm ubuntu@redsystems.top:<dir>/out/RED-Garage.apk <destino local>
        │  08/11: outputs/RED-Speedo-v0.X.apk / out/RED-Garage.apk
        │  09/11: red-speedometer/out/RED-Garage.apk
        │  12/11: out/RED-Garage.apk
        ▼
Instalação no Poco via adb Wi-Fi
        │  08/11 e 09/11: adb install -r <apk> direto (192.168.1.115:5555, depois :42049)
        │  12/11: ./ota/publish-ota.ps1 → OTA dentro do próprio app
        │        (adb shell am start ... --ez ota_check_now true)
        ▼
Verificação: adb shell dumpsys package <pacote> | Select-String 'versionCode|versionName'
        + logcat -s 'RedGarageOTA:*' (12/11) + screencap/pull
```

## 5. O que NÃO foi confirmado (lacunas)

| Item | Status |
|---|---|
| Momento/comando exato da mudança de minSdk 26 → 31 na sessão 08/11 | NÃO CONFIRMADO (v0.4 tinha minSdk 26; no fim da sessão já era 31) |
| Comando exato do salto de versão 0.6 → 0.13 na sessão 08/11 | NÃO CONFIRMADO (versões intermediárias não isoladas no índice) |
| Texto literal completo da tentativa de build remoto da ponte (04:34 UTC, 09/11, heredoc EOF) | NÃO CONFIRMADO (o índice preservou só o erro e os nomes dos scripts) |
| Início do script Python que preparou a base 0.66 (22:55 UTC, 09/11) | TRUNCADO no índice (fim do script preservado na §2.5) |
| Causa exata da não-regeneração do APK nos rebuilds de 13:00:29 e 13:02:12 (12/11) | NÃO CONFIRMADO — hipótese do SVG em `res/drawable` é só inferência |
| Passo intermediário do bump 67 → 69 no manifest principal (09/11) | NÃO CONFIRMADO o comando literal (inferência: 68 reservado à base 0.66 para o OTA detectar 0.67 como mais nova) |
| Comandos de build das versões 0.22–0.29 na sessão 08/11 (um por um) | Não listados individualmente neste relatório — seguem o ciclo padrão da §1.3; versões confirmadas via dumpsys/manifest |

## 6. Resumo dos números

| Sessão | Builds na VM (`python3 build_apk.py`) | `adb install -r` | Publicações OTA | Versões |
|---|---|---|---|---|
| 08/11 | 57 | 35 | 0 | v0.1 → v0.29 (`top.redsystems.speedometer` → `top.redsystems.athlonbridge`) |
| 09/11 | 29 | 28 | 4 (0.66 ×2, 0.67 (67), 0.67 (69)) | v0.29 → v0.67 (69); base 0.66 (68) |
| 12/11 | 6 (staging) | 0 (só OTA) | 3 (0.67.25, 0.67.26, 0.67.27) | 0.67.24 → 0.67.27 (96) (`top.redsystems.garage`) |

**SHA-256 publicados:** 0.66 (66) `f354ce3bd8b9cd6cced473950fb8932791c8f24c479e0f5b28448e528afbca69`; 0.66 (66) republicado `c098d2f9a754ca894a6a2fe8104b4f36ccdafe87bd0e088ca5d6fe99e68a2356`; 0.67 (67) `1ef6c8bf4a8874ee1500830e115411607039fb0d2c3e1e72b770e14599a5146c`; base 0.66 (68) `fa68778adf10411c3dd5088aba84c56c3483ccdcac98420352703ccb757b717b`; 0.67 (69) `014b63ec57f12604b70ee24f9946a50d6833325e61586cd862956eea40fe94f8`; 0.67.25 (94) `0ba0a18c626c73d720fea5e1f2b4beb094043f0ab4df350b2c2c2b06c29c9b68`; 0.67.26 (95) `4c53945c7f731e8d298f16a4d0c8c0189fe1b74863d8d98653b8e08babbb8ee8`; 0.67.27 (96) `8080b22a6d0ce7e36d07cc1558b5a86b49db54eec79e1b7e49a45d634b32f0fe`.

*Método: sessões `.jsonl.zst` lidas do PC via SSH (somente leitura); comandos extraídos do campo `cmd`/`workdir` de cada `custom_tool_call` (`tools.exec_command`) e resultados dos `custom_tool_call_output` correspondentes. Arquivos intermediários de extração em `/tmp` (extract2_*.txt, deploy_*.txt, index_*.txt).*
