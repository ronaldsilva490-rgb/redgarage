# Rollback do Garage 2.0 — 2026-12-10

## O que aconteceu

- A branch `garage-2.0` trouxe duas tentativas de novo visual: **0.68.0
  (code 97)** — arco de RPM segmentado, cards e neon — e **0.69.0
  (code 98)** — Conceito 2, dois mostradores lado a lado.
- Ronald instalou a 0.68.0, achou o visual praticamente igual ao antigo e
  pediu uma mudança total de layout. O Conceito 2 foi implementado e
  publicado via OTA, mas ele avaliou o resultado como "uma verdadeira
  bosta" e pediu para desfazer a branch inteira e voltar à última versão
  estável.

## O que foi feito

- Branch `garage-2.0` **apagada** no GitHub e em todas as cópias locais
  (remota e local). A `main` nunca foi tocada pela 2.0 e segue no commit
  `41355c8` como base.
- Fonte canônica no PC e diretório de build da VM restaurados para o
  conteúdo exato da `main` (**0.67.27**, `MainActivity.java` original).
- Rollback publicado via OTA como **0.67.28 (versionCode 99)**: o código é
  byte a byte o da 0.67.27 estável; só o número da versão subiu, porque o
  OTA só oferece atualização com `versionCode` maior que o instalado
  (o celular estava na 0.69.0, code 98).
- Manifesto OTA verificado no portal: 0.67.28/99, SHA-256 conferido com o
  APK construído.

## Lição registrada

- Mudança de visual no Garage precisa de aprovação no esboço **antes** de
  implementar no app — a 2.0 foi implementada duas vezes sem que o
  esboço aprovado virasse o layout real do celular na primeira tentativa.
- Ronald quer mudança total de layout quando pedir visual novo, não só
  cores e cards. E a palavra final sobre o visual é sempre dele, depois
  de ver no celular.
