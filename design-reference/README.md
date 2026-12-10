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
