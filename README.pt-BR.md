<p align="center"><img src="docs/icon.png" width="128" alt="PS4DM Companion"></p>

<p align="center">
  <a href="README.md"><img alt="English" src="https://img.shields.io/badge/English-6e7681?style=for-the-badge"></a>
  <a href="README.ar.md"><img alt="العربية" src="https://img.shields.io/badge/%D8%A7%D9%84%D8%B9%D8%B1%D8%A8%D9%8A%D8%A9-6e7681?style=for-the-badge"></a>
  <a href="README.pt-BR.md"><img alt="Português (Brasil)" src="https://img.shields.io/badge/Portugu%C3%AAs%20(Brasil)-1f6feb?style=for-the-badge"></a>
</p>

<h1 align="center">PS4DM Companion</h1>

<p align="center">Um app Android que captura links diretos de sites de hospedagem de arquivos e os envia ao <a href="https://github.com/kelvinries/PS4-Download-Manager">PS4 Download Manager</a>, para o próprio console baixar o arquivo.</p>

<p align="center"><a href="https://github.com/sgs2ofameer/PS4DM-Companion-App/releases/latest"><b>⬇ Baixar o APK mais recente</b></a></p>

<table align="center">
  <tr>
    <td align="center"><img src="docs/screenshots/pt-home.png" width="240" alt="Início"><br><sub>Início</sub></td>
    <td align="center"><img src="docs/screenshots/pt-options.png" width="240" alt="Opções de download"><br><sub>Opções de download</sub></td>
    <td align="center"><img src="docs/screenshots/pt-downloads.png" width="240" alt="Downloads do PS4"><br><sub>Downloads do PS4</sub></td>
  </tr>
</table>

## Requisitos

- Um celular com **Android 7.0** ou mais novo.
- Um PS4 com o **[PS4 Download Manager (PS4DM)](https://github.com/kelvinries/PS4-Download-Manager)**. Veja na página dele o que o console precisa.
- O celular e o PS4 na **mesma rede doméstica**.

## Instalação

1. Baixe o APK em **[Releases](https://github.com/sgs2ofameer/PS4DM-Companion-App/releases/latest)**.
2. Abra o arquivo e permita a instalação de apps se o Android pedir.

## Conectar o PS4

1. Abra o **PS4DM** no console. A TV mostra um endereço (porta 8130) e um código de 4 dígitos.
2. Abra o app. A janela **Conexão com o PS4** aparece a cada início até a conexão ficar completa.
3. Toque em **Procurar meu PS4** ou digite o endereço.
4. Digite o código da TV, toque em **Testar conexão** e depois em **Salvar**.

Você pode mudar isso depois em **Configurações → Conexão com o PS4**.

## Capturar e enviar um link

1. Abra no app a página do arquivo em qualquer site de hospedagem.
2. Siga os passos do site e toque no botão de download dele.
3. O link direto é capturado. Abra **Links** e toque em **Enviar ao PS4**.

Você também pode compartilhar um link ou um arquivo de texto de outro app com o PS4DM Companion.

### Opções de download

Antes de enviar, você escolhe:

- A pasta no PS4 (navegue pelas unidades ou crie uma pasta).
- O número de conexões e um limite de velocidade para todos os downloads.
- **TorBox**, com a sua chave de API, inclusive mudar para ele quando um link falhar.
- Extrair e instalar ao terminar, a senha do arquivo compactado e excluí-lo depois.
- Verificação SHA-256.

Ative **Lembrar estas escolhas** para enviar os próximos links direto, ou o envio automático em Configurações.

## Acompanhar os downloads

Abra **⋮ → Downloads do PS4** ou o ícone de download na lista de links:

- Progresso, tamanho, velocidade e tempo restante.
- Pausar, retomar, tentar de novo e remover os concluídos.
- Cancelar pede confirmação, porque **apaga a parte baixada** do PS4.

O botão **PS4** na barra superior abre a página do próprio PS4DM.

## Alertas e mensagens de erro

Depois de enviar um link, o app continua acompanhando o console, também em segundo plano:

- Uma janela (app na tela) ou uma notificação (app em segundo plano) quando um download, o TorBox, uma extração ou instalação falha, quando um arquivo precisa de senha ou quando o TorBox espera você escolher os arquivos.
- As mensagens do PS4DM no seu idioma, e o motivo das recusas comuns do TorBox.
- Soluções quando possível: **Tentar de novo**, **Mudar pasta** ou **Digitar senha**.
- Durante o acompanhamento fica uma notificação silenciosa com o botão **Parar de acompanhar**. Ela some um minuto depois que o console termina.

Permita as notificações quando o Android pedir. A tela de downloads mostra onde os arquivos estão sendo salvos; toque na linha para mudar.

## O navegador integrado

- Guias, guias anônimas, site para computador, puxar para recarregar.
- Favoritos: toque na estrela para adicionar. Segure para editar ou arraste para reordenar.
- Bloqueador de anúncios e pop-ups, com listas atualizáveis e regras próprias.
- Senhas salvas, criptografadas no celular.
- Histórico de links, com pesquisa e exportação.
- Backup e restauração dos dados em um arquivo.
- Temas claro e escuro. Português (Brasil), inglês e árabe, conforme o idioma do celular.

## Atualizações

O app procura novas versões nesta página. Toque em **Atualizar** e confirme a instalação.

## Solução de problemas

| Problema | O que fazer |
|---|---|
| O PS4 não é encontrado | Deixe o PS4DM aberto e confira se os dois estão no mesmo Wi-Fi. Redes de visitantes costumam bloquear. Digite o endereço. |
| Código errado ou ausente | Digite os 4 dígitos mostrados agora na TV. O PS4DM gera um novo código após várias tentativas erradas. |
| Um download falhou | O link pode ter expirado. Abra a página do arquivo de novo e envie o link novo. |
| Sem alertas com o app em segundo plano | Permita as notificações do app. Alguns celulares (Xiaomi, POCO e outros) encerram apps em segundo plano: coloque a bateria do app em **Sem restrições**. |

## Privacidade

Sem contas, sem anúncios, sem estatísticas. Seus dados ficam no celular. O app se conecta aos sites que você abre, ao PS4, aos sites das listas de filtros e ao GitHub (atualizações).

## Desenvolvedor

[@sgs2ofameer no X](https://x.com/sgs2ofameer)

## Licença

Software proprietário. © 2026 @sgs2ofameer. Todos os direitos reservados. O uso pessoal é permitido; copiar, modificar ou redistribuir sem permissão não é.

Este projeto é independente, sem vínculo com a Sony Interactive Entertainment nem com o desenvolvedor do PS4DM. Baixe apenas arquivos que você tem o direito de baixar.
