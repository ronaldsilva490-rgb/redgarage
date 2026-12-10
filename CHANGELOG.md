# CHANGELOG — RED Garage

Formato: versão (versionCode) — data. O histórico anterior a 0.67.27 foi
reconstruído a partir das conversas do Codex e dos arquivos; detalhes
completos em `docs/runbook.md`.

## 0.67.28 (99) — 10/12/2026

- **Rollback do Garage 2.0.** Código idêntico ao da 0.67.27 estável; só o
  número da versão subiu (o celular estava na 0.69.0, code 98, e o OTA só
  oferece atualização com `versionCode` maior).
- Branch `garage-2.0` apagada no GitHub e em todas as cópias locais
  (0.68.0 e 0.69.0). Detalhe em
  `notas/2026-12-10-rollback-garage-2.0.md`.

## 0.67.27 (96) — 12/11/2026

- Versão atual do repositório. Pacote `top.redsystems.garage`, minSdk 31,
  targetSdk 34.
- Ajustes de painel: botão power, posição da engrenagem, investigação da
  telemetria que parava de exibir após desconexão do Athlon.
- Staging de build na VM em `/tmp/garage-modules-stage`.

## 0.67.24–0.67.26 — 12/11/2026

- Progressão rápida no mesmo dia: LEDs do RPM corrigidos (estavam
  acendendo de fora para dentro), escala do velocímetro refeita para
  0–10.000 RPM, investigação da instalação abortada no Poco.
- Pacote renomeado para `garage` (antes citava Athlon no nome).

## 0.67.2 (71) — 09/11/2026

- Fonte espelhada na VM (`~/red-speedometer-build-20261108`).
- Interruptores locais de escrita na ECU: Two-Step, Pops and Bangs e
  Lenta Two-Step (esta exige TPS abaixo de 5%), com permissão sempre
  concedida — sem pedido de confirmação no celular.
- Seletor de foto de capa na engrenagem de configurações, com ajuste de
  posição e opacidade em tempo real.

## 0.67.1 e anteriores — até 09/11/2026

- Painel em paisagem, modo Canvas, GPS com `Location.getSpeed()`,
  sincronização de percursos e sessões GPS com a VM, OTA.
- 0.66 (versionCode 68): base preservada em
  `~/red-speedometer-build-20261108-base` na VM.

## 0.16 (protótipo) — anterior

- Primeira versão integrada GPS + Athlon, descrita no README antigo
  (substituído). Não usar como referência de versão.
