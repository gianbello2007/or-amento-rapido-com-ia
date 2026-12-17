# Orçamento Rápido – app Android

App para o celular com as mesmas funções dos programas do computador, feito para uma pessoa só (os dados ficam no celular):

| Aba | O que faz |
|---|---|
| ⚡ **Orçamento** | Cole o pedido, tire foto da lista ou anexe PDF/planilha. Também dá para usar o **Compartilhar** do WhatsApp, da galeria ou do e-mail e escolher "Orçamento Rápido". O app monta a lista com código, quantidade e confiança. Toque num item para trocar o código (com busca no catálogo). Depois: **Copiar** a lista `código;quantidade`, **Enviar** o resumo, gerar o **Excel** e **Salvar** no histórico. |
| 📌 **Regras** | **Testar busca**: veja o que a busca acha e guarde casos de teste. **Regras** e **Sinônimos**: crie, edite e apague (com conferência dos códigos). **Precisão**: a % de acerto da busca e onde ela erra. |
| ✨ **Aprimorar** | As correções dos orçamentos salvos viram regras e casos de teste com um toque. A IA também pode sugerir regras gerais e sinônimos, e escrever termos de busca (apelidos) para os produtos. |
| ⚙️ **Ajustes** | Chave da IA, modelo e capricho; catálogo novo a partir do relatório de vendas (xlsx/csv); backup e restauração; procurar versão nova do app. |

Sem a chave da IA o app funciona com pedidos em texto, usando só a busca do celular. Fotos e PDF precisam da IA.

## Instalar no celular

1. Baixe o arquivo `OrcamentoRapido-x.y.z.apk` no celular (nas [Releases do GitHub](https://github.com/gianbello2007/or-amento-rapido-com-ia/releases) ou pelo arquivo que você recebeu).
2. Toque no arquivo. Na primeira vez o Android pede para **permitir instalar apps desta fonte** (o navegador ou o gerenciador de arquivos): permita.
3. Abra o app, vá em **Ajustes** e cole a chave da API (crie em [platform.claude.com/settings/keys](https://platform.claude.com/settings/keys)). A chave fica guardada criptografada no celular.

## Atualizar

Em **Ajustes › Procurar versão nova**. Baixe e instale por cima: os dados continuam, porque toda versão é assinada com a mesma chave. Faça um **backup** de vez em quando (Ajustes › Fazer backup).

## Como funciona por dentro

- `core/`: Kotlin puro, sem Android. É a mesma lógica dos programas em Python (`orcamento_ia/`): normalização, busca, regras, leitura do pedido, montagem, IA, Excel e manutenção. Os testes (`./gradlew :core:test`) conferem que a busca em Kotlin dá os mesmos resultados da versão em Python em 50 pedidos de referência.
- `app/`: as telas (Jetpack Compose). Todo trabalho pesado roda em segundo plano, então a tela não trava. Os testes das telas (`./gradlew :app:testDebugUnitTest`) usam o app como uma pessoa e salvam prints em `app/build/telas/`.
- A IA é o Claude, pelo SDK oficial da Anthropic em Java (`com.anthropic:anthropic-java`). Se o modelo recusar um pedido, a API tenta de novo com outro modelo (fallback do servidor).
- Os dados iniciais são os CSV da pasta `dados/` do repositório. No celular eles ficam em arquivos com o mesmo formato, então o backup abre no Excel e os CSV podem ir e vir entre o celular e o computador.

## Gerar o APK

Precisa do JDK 17+ e do Android SDK (plataforma 37.2):

```bash
cd android
```

```bash
./gradlew :core:test :app:testDebugUnitTest :app:assembleRelease
```

O APK sai em `app/build/outputs/apk/release/app-release.apk`.

### Assinatura (importante para as atualizações)

O celular só aceita uma versão nova por cima da antiga se as duas tiverem a **mesma assinatura**. A chave fica fora do repositório:

- no computador: crie `android/keystore.properties` (já está no `.gitignore`) com
  `storeFile=`, `storePassword=`, `keyAlias=` e `keyPassword=`;
- no GitHub Actions: cadastre em **Settings › Secrets and variables › Actions** os segredos
  `ANDROID_KEYSTORE_BASE64` (o arquivo `.jks` em base64), `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` e `ANDROID_KEY_PASSWORD`.

Guarde o arquivo da chave num lugar seguro. Se ele se perder, a próxima versão não instala por cima: será preciso fazer backup, desinstalar, instalar e restaurar.

### Publicar uma versão nova

1. Aumente `versionCode` (sempre +1) e mude `versionName` em `android/versao.properties`.
2. Quando a mudança entra no `main`, o GitHub Actions (`.github/workflows/android.yml`) roda os testes, gera o APK assinado e cria a Release `android-vX.Y.Z`. O botão "Procurar versão nova" do app passa a encontrá-la.
