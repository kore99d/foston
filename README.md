# Oficina Patinete Tool

App Android (Kotlin + Compose) para controlar patinetes elétricos e motos
elétricas via Bluetooth Low Energy (BLE): limite de velocidade, trava de
roda e limite de corrente (amperagem) — feito para funcionar com **marcas e
controladoras diferentes**, não só Foston.

Como não existe protocolo BLE único entre fabricantes (cada controladora
usa o seu), o app tem duas abas:

- **Controle**: tela normal, com os perfis já conhecidos (Foston e
  qualquer outro que a oficina já tenha salvo).
- **Explorador BLE**: conecta em QUALQUER display/controladora, mostra
  todos os serviços e características BLE do aparelho, deixa enviar bytes
  manuais e ver as respostas ao vivo — é assim que você descobre o
  protocolo de uma marca nova direto no celular, sem precisar de
  Wireshark. Depois de achar os comandos certos (testando: qual byte
  muda a velocidade, qual trava a roda etc.), toque em "Salvar como
  perfil" e essa marca/modelo passa a aparecer na aba Controle para
  sempre, em qualquer patinete ou moto daquele mesmo modelo.

## Como compilar o APK

1. Instale o **Android Studio** (gratuito).
2. Abra esta pasta (`PatineteTool`) como projeto.
3. Deixe o Gradle sincronizar (baixa as dependências automaticamente).
4. Menu **Build > Build Bundle(s) / APK(s) > Build APK(s)**.
5. O APK fica em `app/build/outputs/apk/debug/app-debug.apk`. Copie pro
   celular e instale (ative "Instalar apps de fontes desconhecidas").

Não precisa de conta de desenvolvedor nem de publicar na Play Store para
uso interno na oficina.

## IMPORTANTE: por que os comandos ainda são "templates"

Não existe especificação pública oficial do protocolo BLE da Foston. Os
UUIDs e os bytes de comando em `ScooterProtocols.kt` seguem um padrão
genérico comum em controladores clone chineses (frame `55 AA`), só para o
app já compilar e já conectar. **Eles podem não bater exatamente com o
firmware do seu patinete.** Antes de usar em um cliente, confirme os
valores reais. Dois caminhos práticos:

### Caminho 1 — Capturar o tráfego do app oficial da Foston (mais confiável)

1. No celular Android: **Ajustes > Opções do desenvolvedor > Ativar log
   HCI do Bluetooth** (nome varia por fabricante de celular).
2. Abra o app oficial da Foston, conecte no patinete e execute, uma de
   cada vez, as ações que quer copiar: subir velocidade, travar roda,
   mudar modo ECO/Sport, etc.
3. Gere um relatório de bug (`adb bugreport` ou Ajustes > Sobre o
   telefone > Enviar informações de diagnóstico) e extraia o arquivo
   `btsnoop_hci.log`.
4. Abra esse arquivo no **Wireshark**, filtre por `btatt.opcode == 0x12`
   (Write Request) ou `btatt`. Cada ação que você fez no passo 2 vai
   aparecer como um pacote GATT Write com os bytes exatos enviados ao
   patinete, e o UUID da característica usada.
5. Copie esses UUIDs e bytes para um novo `ScooterProtocolProfile` em
   `ScooterProtocols.kt` (duplique o `GENERIC_TEMPLATE` e ajuste).

### Caminho 2 — Decompilar o APK oficial da Foston

1. Baixe o APK oficial (se existir na Play Store) com uma ferramenta tipo
   `apkpure`/backup local do celular.
2. Use o **jadx** (gratuito) para abrir o APK e procurar por classes com
   nome tipo `BleProtocol`, `Command`, `Scooter...Manager` — geralmente é
   ali que estão o UUID do serviço/característica e a montagem do
   checksum.
3. Replique a lógica encontrada dentro de `ScooterCommandSet` no projeto.

## Adicionando um novo modelo/marca

Duas formas, dos dois tipos de perfil que o app tem:

**1. Pela própria oficina, direto no celular (recomendado para marcas
novas de patinete ou moto):** use a aba "Explorador BLE", teste os
comandos manualmente e toque em "Salvar como perfil". Fica gravado no
celular e aparece na aba Controle — sem precisar recompilar o app nem
mexer em código. Isso é o que faz o app realmente escalar para qualquer
marca que aparecer na oficina.

**2. Direto no código (perfis de fábrica, vão junto no APK):** em
`ScooterProtocols.kt`, duplique um bloco `ScooterProtocolProfile(...)`,
dê um `modelId` novo e troque UUIDs/bytes conforme descoberto. Use essa
opção para os modelos que a oficina mexe com mais frequência, assim já
vêm prontos em qualquer celular que instalar o APK.

### Sobre motos elétricas

A mesma arquitetura serve para moto elétrica: na prática, pra app de
celular, o que importa é se o controlador/display da moto fala BLE (a
maioria dos modelos populares no Brasil fala) — o Explorador BLE funciona
igual, independente de ser rotulado "patinete" ou "moto" pelo fabricante.
Controladoras que só têm porta serial/CAN com fio (sem Bluetooth) não dá
pra alcançar por este app; nesse caso precisaria de um adaptador
BLE-serial físico, o que é outro projeto.

## Observação sobre segurança/legislação

Patinetes elétricos têm limite legal de velocidade para circular em vias
públicas no Brasil (normalmente até 25 km/h, variando por regulamentação
municipal/CONTRAN para "ciclomotor"/"equipamento de mobilidade
autopropelido"). Desbloquear velocidade/corrente acima da homologação de
fábrica é uma decisão do cliente sobre o próprio equipamento, mas vale
avisá-lo sobre:
- possível perda de garantia do fabricante;
- risco de uso fora do permitido em vias públicas;
- maior estresse no motor/bateria com corrente acima do projetado.
