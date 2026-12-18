# BioVRML 2.0

Treino em realidade virtual do posicionamento dos **10 eletrodos do ECG de 12 derivações**, para Android
(óculos tipo Cardboard ou tela única). É a recriação do [BioVRML3d](https://github.com/marcelnagm/BioVRML3d),
que era Java 3D + VRML no desktop.

O aluno pega cada eletrodo numa bandeja, posiciona no paciente e o sistema diz se está **correto ou não**:

| Eletrodo | Local correto |
|---|---|
| **PE / LA** – Punho Esquerdo | antebraço esquerdo, junto ao punho |
| **PD / RA** – Punho Direito | antebraço direito, junto ao punho |
| **TE / LL** – Tornozelo Esquerdo | perna esquerda, junto ao tornozelo |
| **TD / RL** – Tornozelo Direito | perna direita, junto ao tornozelo |
| **V1** | 4º espaço intercostal, borda esternal **direita** |
| **V2** | 4º espaço intercostal, borda esternal **esquerda** |
| **V3** | ponto médio entre V2 e V4 |
| **V4** | 5º espaço intercostal, linha hemiclavicular esquerda |
| **V5** | mesmo nível de V4, linha axilar anterior |
| **V6** | mesmo nível de V4, linha axilar média |

Cores dos eletrodos no padrão IEC 60601 (usado no Brasil).

## Como usar

- **Olhar** é o cursor (a mira). **Toque curto na tela** (ou o botão do Cardboard / botão A de um controle) é o clique.
- Olhe para um eletrodo na bandeja → toque (pega). Olhe para o paciente → toque (posiciona).
  Tocar no vazio (parede, teto) devolve o eletrodo à bandeja; tocar num eletrodo já colocado o pega de volta.
- O **painel** lista os 10 eletrodos com verde/vermelho, igual ao "Painel de Verificação de Plugs" do original,
  e mostra a dica de correção (ex.: "Mova cerca de 3 cm para a cabeça"). Os botões do painel funcionam pelo olhar + toque.
- **Volume +** alterna entre VR estéreo (lado a lado) e tela única.

### Andar pela sala

A sala tem paredes, teto, uma porta (parede dos pés) e uma janela (parede à esquerda) para você se orientar.
O celular só mede a rotação da cabeça, não a posição, então andar de verdade não é possível; por isso há formas
virtuais de se deslocar (todas bloqueadas por paredes e pela maca):

**Regras de movimento:** o examinador só anda **para os lados ou para trás** (não se aproxima do paciente andando;
para chegar perto use o teleporte ou o botão "Ir para"), e **não passa para trás do painel** (limites de 1,6 m para cada
lado do eixo da maca e 1,1 m além da cabeça).

**Eletrodo correto fica fixo:** ao ser colocado na posição correta (e com o resultado à vista: Guiado, Treino ou Prova
depois de "Verificar") ele é travado e não pode mais ser pego, para não atrapalhar os demais. "Reiniciar" destrava tudo.

**Aparelho de ECG:** fica encostado na cabeceira da maca, acima da cabeça do paciente, **perpendicular à maca**, baixo,
com a tela voltada para os pés (não esconde o painel). O botão **"Olhar o ECG"** do painel vira a sua cabeça para a tela. Olhe para o botão
redondo (vermelho = desligado, verde = ligado) e toque para ligar ou desligar. A tela preta mostra o traçado em
varredura, que se repete continuamente:
- **verde, normal** quando os 10 eletrodos estão corretos;
- **linha quase reta ("ELETRODO SOLTO")** enquanto falta algum eletrodo;
- **complexos invertidos** quando LA e RA estão trocados;
- **sinal irregular com ruído** quando algum outro eletrodo está mal posicionado.
Na Prova, a tela só mostra o sinal depois de "Verificar" (para não revelar o que está errado antes da hora).
O suporte com os conectores fica 25 cm mais alto.

- **Teleporte:** olhe para o chão (aparece um disco azul) e dê um **toque curto** para ir até lá.
  Com um eletrodo na mão, você teleporta e continua segurando.
- **Caminhar:** **segure a tela** (ou o botão A) para andar na direção do olhar, na horizontal; solte para parar.
- **Controle Bluetooth:** o direcional analógico anda para frente/trás e de lado.
- **Ir para** (botão do painel): atalho que leva ao próximo ponto de vista (lado direito → lateral esquerda → pés)
  já olhando para o paciente.

A bandeja de eletrodos e o painel ficam do lado da maca em que você está e se reposicionam quando você troca de lado;
o painel gira para ficar sempre de frente para você e cresce com a distância. Dos pés dá para alcançar os 10 alvos;
de um dos lados, alguns (V5/V6 e um dos punhos) ficam escondidos atrás do corpo, como na vida real.

Botões do painel:

- **Selecionar eletrodo** – habilita pegar e posicionar eletrodos.
- **Reiniciar** – tira todos os eletrodos.
- **Modo** – *Guiado* (mostra os alvos no corpo + resultado ao vivo), *Treino* (resultado ao vivo, como no original),
  *Prova* (sem retorno até tocar em **Verificar**).
- **Nível** – tolerância Fácil (×1,5) / Normal / Difícil (×0,6).
- **Ir para** – teleporta para o próximo ponto de vista predefinido.

## Regra de correção

Cada eletrodo tem identidade (diferente do original, que só pintava de verde o local ocupado):

1. está a até *tolerância* do **seu** alvo (punhos/tornozelos 5 cm; V1/V2 2 cm; V3–V6 2,5 cm; × nível); e
2. o seu alvo é o mais próximo entre os 10.

Resultados possíveis: **correto**, **errado** (com distância e direção de correção) ou **local de outro eletrodo**
(ex.: V1 colocado onde vai o V2). O exame está completo quando os 10 estão corretos.
O código está em `PlacementValidator`; os alvos e tolerâncias em `BodyModel`.

## Estrutura

```
core/   Java puro (sem Android): corpo, alvos anatômicos, regras, controlador de interação, malhas, matrizes.
        Testável no PC: ./gradlew :core:selfTest
app/    Android: renderizador OpenGL ES 2.0 estéreo, giroscópio (HeadTracker), painel (HudPainter), Activity.
docs/   Análise do projeto original e mapa de migração.
```

- Há **dois pacientes**, alternados pelo botão **Paciente** do painel (o exame recomeça; modo e nível são mantidos): o homem (`Homem.wrl`) e a mulher (`mulher.wrl`), ambos do projeto original. Cada um tem alvos próprios medidos na malha (`models/patient*.properties`). O **paciente** masculino é o avatar `Homem.wrl` do projeto original, convertido para OBJ e deitado na maca
  (`tools/make_patient.py m|f` + `tools/wrl2obj.py`; resultado em `core/src/main/resources/models/` e a textura em
  `app/src/main/assets/`). Os braços são afastados ~26° para liberar a linha axilar média (V6). O raio do olhar acha a pele
  na própria malha (`TriMesh`) e os alvos V1–V6/membros são calculados sobre ela. Se o modelo não carregar, o app usa o
  corpo procedural de reserva (cápsulas).
- A **sala** é um consultório: piso de madeira, forro de placas com painéis de luz, **lâmpada pendente** sobre o paciente
  (a fonte de luz da cena), lambri e rodapé, janela com cortinas, estante, mesa com monitor, arquivo, plantas e pôsteres
  (posição dos eletrodos, coração, fita de ECG, relógio de parede com a hora real, diplomas, calendário, mural...).
- **Dica fixa:** depois de posicionar um eletrodo no lugar errado, o painel mantém a dica de correção (também enquanto
  o eletrodo está na mão) e nenhum texto de "olhar para..." a substitui até acertar.
- Eixos da cena (metros): y = cima, z = em direção aos pés, topo da maca em y = 0; a cabeça fica em -z e a face para cima:
  a **direita do paciente é -x** e a esquerda é +x (`BodyModel.patientLeftSign()`).

## Compilar

Requisitos: Android Studio (ou JDK 17 + Android SDK 34). Abra a pasta no Android Studio ou:

```
./gradlew :app:assembleDebug        # gera app/build/outputs/apk/debug/app-debug.apk
./gradlew :core:selfTest            # testes do núcleo (não precisa de Android)
```

Aparelho: Android 7.0+ (API 24), OpenGL ES 2.0 e giroscópio / sensor de vetor de rotação.

## Estado atual e limitações

- O **núcleo está testado** (11439 verificações, rodando com o homem, a mulher e o corpo de reserva: geometria, regras, dicas de direção, malhas, painel, sala e locomoção,
  fluxo completo de olhar/toque).
- O **app Android ainda não foi compilado nem executado num aparelho** (o ambiente onde foi escrito não tem Android SDK).
  Foi compilado apenas contra stubs das APIs do Android, e a conversão dos eixos do giroscópio foi conferida numericamente.
  Isso vale também para a locomoção (teleporte, caminhar segurando o toque, direcional): a lógica está no núcleo e testada;
  a sensação de conforto ao andar em VR ainda precisam ser avaliadas num aparelho.
- Os rótulos das estações ("Lado direito" em x < 0 / "Lateral esquerda" em x > 0) seguem o lado anatômico do paciente.
  Falta: gerar o APK, testar num aparelho/emulador e ajustar conforto (altura dos olhos, tamanhos).
- Sem correção de distorção das lentes: a imagem é lado a lado simples. Para óculos Cardboard com boa qualidade,
  o próximo passo é integrar o SDK do Cardboard ou OpenXR.
- Fora do escopo desta versão (existiam no original): livro, EEG e EMG, fios. Os pôsteres e a decoração são desenhados por código (`DecorPainter`), sem as texturas originais.
- Posições e tolerâncias seguem a descrição clássica das derivações num adulto genérico; é ferramenta de treino,
  não referência clínica. Variações anatômicas (mama, biotipo) não são modeladas.

## APK pelo GitHub Actions

O workflow `.github/workflows/android.yml` roda a cada push na `main`, em pull requests e manualmente
(aba **Actions → Android APK → Run workflow**). Ele executa o autoteste do núcleo e gera o APK de debug.

- **Baixar o APK:** abra a execução em *Actions* e baixe o artefato **BioVRML2.0-debug-apk** (fica 30 dias).
- **Release:** ao enviar uma tag `v*` (ex.: `git tag v0.1.0 && git push origin v0.1.0`), o APK também é anexado a um Release.
- O APK é de **debug** (assinado com a chave de debug), instalável direto no aparelho com "instalar de fontes desconhecidas".
  Para publicar na Play Store seria preciso um APK/AAB de release assinado com uma chave sua.
