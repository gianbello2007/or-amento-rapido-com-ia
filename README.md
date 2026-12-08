# Orçamento rápido com IA

Estou criando uma forma mais rápida e eficiente de montar orçamentos, ainda usando o sistema próprio da empresa.

A IA lê o pedido do cliente (texto, print ou foto), acha o código de cada item no catálogo da loja e devolve uma lista com código e quantidade. Ela não lança nada no sistema: eu reviso os itens marcados para conferir e digito.

## Arquivos

| Arquivo | O que é |
|---|---|
| `instrucoes_do_projeto.txt` | O "manual" da IA: como montar a tabela, quando marcar para conferir, nunca inventar código. |
| `dados/catalogo_loja.csv` | Produtos vendidos em 2026, do mais vendido para o menos vendido (só código e descrição). |
| `dados/regras_da_loja.csv` | Como a loja interpreta os pedidos (apelidos, trocas de marca, padrões). É aqui que a IA "aprende". |

O catálogo publicado aqui não tem quantidades nem preços. A versão completa, usada no Projeto do Claude, fica só comigo.

## Como usar

1. No Claude, crie um Projeto chamado "Orçamentos".
2. Cole o texto de `instrucoes_do_projeto.txt` nas instruções do Projeto.
3. Envie o catálogo e as regras para os arquivos do Projeto.
4. Para cada orçamento, abra uma conversa nova no Projeto e cole o pedido.
5. Confira as linhas marcadas "Conferir" ou "Não achei" e lance no sistema.

## Como a IA melhora com o tempo

- Quando ela errar, corrijo na conversa e ela devolve a regra nova no formato da planilha.
- A regra vai para `dados/regras_da_loja.csv` (e para a planilha de regras).
- Uma vez por semana, atualizo o arquivo de regras no Projeto.
- A cada 3 ou 6 meses, puxo um relatório de vendas novo do sistema e gero o catálogo de novo.

## Formato das regras

`Quando o cliente pede ; Lançar ; Regra / observação ; Vem de`

Exemplo: `Disjuntor sem número de polos ; Bipolar ; Sempre bipolar quando o cliente não diz ; Você (08/12)`

## Pendências

- Cogumelo verde 1NA+1NF: lançar com o bloco NF ou não?
- Código 9544: é cabo 2,5 verde ou vermelho no sistema?
