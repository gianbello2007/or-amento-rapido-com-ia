# Orçamento rápido com IA

Estou criando uma forma mais rápida e eficiente de montar orçamentos, ainda usando o sistema próprio da empresa.

A IA lê o pedido do cliente (texto, print, foto, PDF ou planilha), acha o código de cada item no catálogo da loja e devolve uma lista com código e quantidade. Ela não lança nada no sistema: eu reviso os itens marcados para conferir e digito.

O projeto tem **dois aplicativos** em Python:

| Aplicativo | Para que serve | Como abrir |
|---|---|---|
| **Orçamento** (`app_orcamento.py`) | Só monta o orçamento: cole o pedido ou envie a foto, confira a tabela, copie a lista `código;quantidade` e baixe o Excel. | `abrir_orcamento.bat` |
| **Manutenção** (`app_manutencao.py`) | Deixa as buscas e as planilhas mais precisas: testa a busca, transforma correções em regras, edita regras e sinônimos, gera o catálogo novo a partir do relatório de vendas, pede à IA termos de busca e gera a planilha mestre em Excel. | `abrir_manutencao.bat` |

Também há um **app Android** (pasta [`android/`](android/README.md)) com a montagem dos orçamentos, as configurações e o aprimoramento da IA, das regras e da precisão, tudo no celular.

O jeito antigo (Projeto do Claude com as instruções e os CSV) continua funcionando: veja [Usar no Projeto do Claude](#usar-no-projeto-do-claude).

## Instalação (uma vez)

1. Instale o **Python 3.13** pelo site [python.org](https://www.python.org/downloads/windows/): em Windows de 64 bits, "Windows installer (64-bit)"; em **Windows de 32 bits**, "Windows installer (32-bit)". Na primeira tela, marque "Add python.exe to PATH". Servem as versões 3.10 a 3.14, de 32 ou 64 bits (no Windows 8.1, use o Python 3.12; o Windows 7 não é suportado).
2. Dê dois cliques em `instalar.bat`. Ele procura um Python compatível, cria um ambiente só deste projeto (pasta `.venv`) e instala as bibliotecas nele, sem mexer em outros programas do computador.
3. Para usar a IA, crie uma chave em [platform.claude.com/settings/keys](https://platform.claude.com/settings/keys), abra um dos aplicativos, clique em **Chave da IA...** e cole a chave. Ela fica guardada só no seu computador (no Windows, protegida pela sua conta de usuário), em `%APPDATA%\OrcamentoRapido`. Ali também se escolhe o modelo e o capricho da IA.

Sem a IA configurada os aplicativos funcionam do mesmo jeito com pedidos em texto, usando só a busca local. Fotos e PDF precisam da IA.

Os aplicativos são janelas normais do Windows (Tkinter, que já vem com o Python): não precisam de navegador e funcionam em computadores de 32 e de 64 bits. Se o `instalar.bat` der erro, apague a pasta `.venv` e rode de novo. Fora do Windows: `python3 -m venv .venv`, `.venv/bin/python -m pip install -r requirements.txt` e `.venv/bin/python app_orcamento.py`.

## Aplicativo de orçamento

1. Abra com `abrir_orcamento.bat`.
2. Cole o pedido e/ou anexe as fotos, PDF ou planilha do cliente. Prints copiados (Win+Shift+S, foto do WhatsApp Web) entram com **Ctrl+V** no campo do pedido ou com o botão **Colar print**.
3. Clique em **Montar orçamento** (ou Ctrl+Enter).
4. Confira as linhas laranja (**Conferir**) e vermelhas (**Não achei**). Para corrigir, dê dois cliques no item: troque o código (com os candidatos da busca e uma busca no catálogo) ou a quantidade.
5. Copie a lista **Para digitar no sistema** ou salve o Excel.
6. Clique em **Salvar no histórico**: é assim que o sistema aprende com as suas correções.

Como ele monta:

1. **Lê o pedido**: a IA separa os itens (quantidade, unidade e frases de busca), inclusive de fotos de listas escritas à mão.
2. **Busca**: para cada item, a busca local acha os produtos mais parecidos do catálogo e as regras da loja que se aplicam.
3. **Escolhe**: a IA escolhe o código entre os candidatos seguindo as regras e diz a confiança (Alta, Média, Conferir, Não achei), o que conferir e as perguntas para o cliente.
4. **Confere**: todo código é validado contra o catálogo. Código inventado nunca chega ao orçamento.

Confiança:

- 🟢 **Alta**: o item e a especificação batem com o catálogo ou com uma regra.
- 🟡 **Média**: escolhido por uma regra padrão ou pelo item mais vendido.
- 🟠 **Conferir**: falta informação, a medida não existe ou a unidade (peça ou pacote) não está clara.
- 🔴 **Não achei**: não existe nada parecido no catálogo.

## Aplicativo de manutenção

| Aba | O que faz |
|---|---|
| 🔎 Testar a busca | Escreva como o cliente pediria e veja o que a busca acha, com a nota e o motivo. Guarde casos de teste e veja a **% de acerto** da busca. |
| 🎓 Aprender com orçamentos | Lista as correções feitas nos orçamentos salvos. Com um clique elas viram regras e casos de teste. A IA também pode propor regras gerais e sinônimos a partir delas. |
| 📌 Regras | Edita `regras_da_loja.csv` e confere os códigos de cada regra (código que não existe, regra pendente). |
| 🔤 Sinônimos | Edita `sinonimos.csv` (ex.: `disj = disjuntor`, `2p = bipolar`, `enforca gato = abraçadeira nylon`) e mostra as abreviações do catálogo que ainda não têm sinônimo. |
| 📦 Catálogo | Recebe o relatório de vendas do sistema (Excel ou CSV), reconhece as colunas, mostra o que entrou e saiu e grava o catálogo novo, do mais vendido para o menos vendido. |
| 🤖 Termos com IA | A IA escreve como os clientes costumam pedir cada produto (apelidos, nome popular). A busca passa a achar esses termos. |
| 📊 Planilha Excel | Gera a planilha mestre (catálogo com categoria, medidas e cor, regras conferidas, sinônimos, testes e pendências). Dá para editar regras, sinônimos e termos no Excel e importar de volta. |

## Como o sistema melhora com o tempo

1. No app de orçamento, corrijo o que veio errado e clico em **Salvar no histórico**.
2. No app de manutenção, aba **Aprender**, transformo as correções em regras (e casos de teste).
3. Na aba **Testar a busca**, confiro se a % de acerto subiu. Onde a busca erra, acrescento um sinônimo ou um termo de busca.
4. A cada 3 ou 6 meses, puxo um relatório de vendas novo do sistema e gero o catálogo de novo na aba **Catálogo**.

## Arquivos

| Arquivo | O que é |
|---|---|
| `app_orcamento.py` | Aplicativo de orçamento. |
| `app_manutencao.py` | Aplicativo de manutenção. |
| `orcamento_ia/` | O código compartilhado: leitura do pedido, busca, IA, montagem, Excel e manutenção. |
| `android/` | O app Android (Kotlin). Veja [android/README.md](android/README.md). |
| `instrucoes_do_projeto.txt` | O "manual" da IA para usar no Projeto do Claude. |
| `dados/catalogo_loja.csv` | Produtos vendidos, do mais vendido para o menos vendido (só código e descrição). |
| `dados/regras_da_loja.csv` | Como a loja interpreta os pedidos (apelidos, trocas de marca, padrões). As regras valem mais que o catálogo. |
| `dados/sinonimos.csv` | Abreviações e jeitos de falar (`disj` = `disjuntor`, `fio` = `cabo`). Valem para o pedido e para o catálogo. |
| `dados/termos_busca.csv` | Termos de busca extras por código (criado pela aba Termos com IA). |
| `dados/testes_busca.csv` | Casos de teste: pedido → código certo. Medem a precisão da busca. |
| `dados/privado/catalogo_completo.csv` | Catálogo com quantidade vendida e preço médio. **Não vai para o GitHub.** Se existir, os apps usam este. |
| `dados/historico/` | Orçamentos salvos (proposto x lançado). **Não vai para o GitHub.** |

O catálogo publicado aqui não tem quantidades nem preços. A versão completa fica só comigo, em `dados/privado/` (a aba Catálogo grava as duas versões).

Os CSV usam `;`, UTF-8 com BOM e abrem direto no Excel.

## Formato das regras

`Quando o cliente pede ; Lançar ; Regra / observação ; Vem de`

Exemplo: `Disjuntor sem número de polos ; Bipolar ; Sempre bipolar quando o cliente não diz ; Você (08/12)`

Na coluna **Lançar**, os números são os códigos que a regra manda lançar (`990 + 4330` lança os dois). Termine com `?` para marcar a regra como pendente.

## Linha de comando

```bash
python -m orcamento_ia montar pedido.txt foto.jpg --excel orcamento.xlsx
```

```bash
python -m orcamento_ia buscar "disj 2p 20a"
```

```bash
python -m orcamento_ia testar
```

```bash
python -m orcamento_ia planilha
```

Use `--sem-ia` no `montar` para usar só a busca local. Para rodar os testes do código: `python -m pytest`.

Configurações por variável de ambiente: `ORCAMENTO_MODELO` (padrão `claude-opus-5-5`), `ORCAMENTO_ESFORCO` (`low`, `medium`, `high`; padrão `medium`) e `ORCAMENTO_SEM_IA=1` para desligar a IA.

## Usar no Projeto do Claude

1. No Claude, crie um Projeto chamado "Orçamentos".
2. Cole o texto de `instrucoes_do_projeto.txt` nas instruções do Projeto.
3. Envie o catálogo, as regras e os sinônimos para os arquivos do Projeto.
4. Para cada orçamento, abra uma conversa nova no Projeto e cole o pedido.
5. Confira as linhas marcadas "Conferir" ou "Não achei" e lance no sistema.
6. Quando ela errar, corrija na conversa: ela devolve a regra nova no formato da planilha, que vai para `dados/regras_da_loja.csv`.

## Pendências

- Cogumelo verde 1NA+1NF: lançar com o bloco NF ou não?
- Código 9544: é cabo 2,5 verde ou vermelho no sistema?
