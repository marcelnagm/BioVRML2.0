# Análise do BioVRML3d (original) e mapa de migração

Fonte: https://github.com/marcelnagm/BioVRML3d (Java 3D, Swing, VRML 97). Pastas: `Vrml3d/` e
`Vrml3d v2 c fullscreen/` (mesma base), `Modelagens/` (modelos `.wrl`/`.max` e texturas).

## Como o original funcionava

| Peça | Classe / arquivo | O que faz |
|---|---|---|
| Cena e exame | `core/My_VRML.java` | `Monta_ECG/EEG/EMG` carregam maca, aparelho, paciente e livro (`.wrl` via `VrmlLoader`), posicionam por coordenadas fixas e registram as caixas proibidas e as caixas-alvo. |
| Eletrodo ("plug") | `core/Plug.java`, `core/Objeto.java` | `TransformGroup` com limites de movimento em X, Z e rotação. |
| Alvos | `My_VRML.Monta_ECG` → `getApp().getPosicoes()` | 10 `BoundingBox` fixas (punho E, punho D, tornozelo E, tornozelo D, V1…V6). |
| Verificação | `GUI/Vrml3dPainel.java` | A cada 100 ms: para cada plug, testa se a posição está dentro de alguma caixa-alvo; pinta de verde o indicador **daquela caixa**. |
| Colisão | `core/Colisao.java`, `BoundMulti.java` | Se o plug entra numa caixa proibida (corpo/maca), sobe 1 cm por verificação. |
| Entrada | `core/Interface.java`, `Camera.java` | Mouse (pegar/arrastar, roda para altura) e teclado (setas, PgUp/PgDn, A/D/W/S para girar); modo "colocação de plugs" com câmera de cima e modo 1ª pessoa. |

Pontos relevantes para a migração:

- O exame está correto quando **todos os 10 indicadores estão verdes** (texto do menu de ajuda do original).
- O original **não distingue qual plug está em qual alvo**: qualquer plug dentro da caixa de V3 acende V3.
- Os alvos são caixas em coordenadas do mundo do modelo (escala 0,54 e posição do paciente); trocar o modelo exige
  recalibrar todas.
- Só o modo ECG tem as 10 caixas-alvo; EEG e EMG só têm as caixas proibidas.

## Como cada peça foi recriada

| Original | BioVRML 2.0 |
|---|---|
| `.wrl` do paciente/maca | Corpo procedural (`BodyModel`): primitivas com campo de distância; a pele é achada por ray marching. |
| `BoundingBox` dos alvos | Pontos anatômicos na pele (V1–V6 por comprimento de arco a partir do esterno, nível dos espaços intercostais) + raio de tolerância por eletrodo e nível. |
| Plug arrastado | Eletrodo com identidade, pego/posicionado por olhar + toque (`TrainingController`). |
| Caixas proibidas + colisão | O raio do olhar só pousa na pele; não há como atravessar o corpo. |
| `Vrml3dPainel` | Painel 3D (`HudPainter`/`HudLayout`) com verde/vermelho, distância, dica de correção e botões. |
| Câmera de colocação / 1ª pessoa | Giroscópio (`HeadTracker`) + três posições de examinador (direita, esquerda, pés). |
| Teclado e mouse | Olhar, toque, volume +. |

## Para usar os `.wrl` originais no lugar do corpo procedural

1. Converter para glTF/OBJ (ex.: Blender importa VRML97 em *File > Import > X3D Extensible 3D*, que lê `.wrl`).
2. Carregar a malha no `VrRenderer` no lugar de `buildStaticScene()`.
3. Substituir `BodyModel.sdf` por uma consulta de raio contra a malha, e recalcular os alvos (`buildTargets`) sobre essa pele.
   Os testes em `CoreSelfTest` continuam valendo como especificação (alvos na pele, relações V1–V6, regras).
