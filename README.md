# Cliente web de IA em Java

Projeto minimo em Java que sobe um servidor HTTP local, exibe uma interface web e encaminha perguntas para a API da OpenAI.

## Requisitos

- JDK 17 ou superior instalado e disponivel em `java` e `javac`
- Variavel de ambiente `OPENAI_API_KEY` configurada no sistema

JDK 25 funciona com esse projeto.

## Como executar no Windows

1. Configure a chave de API no terminal atual:
   ```bat
   set OPENAI_API_KEY=sua_chave_aqui

   ```
2. Opcionalmente escolha outro modelo:
   ```bat
   set OPENAI_MODEL=gpt-4.1-mini
   ```
3. Inicie o servidor:
   ```bat
   run.bat
   ```
4. Abra `http://localhost:8080` no navegador.

## Teste rapido (chave no codigo)

Se quiser apenas testar rapido sem configurar variavel de ambiente, abra `src/Main.java` e preencha o valor de `LOCAL_TEST_API_KEY`.

Antes de enviar para o GitHub, volte `LOCAL_TEST_API_KEY` para vazio.

Depois execute:

```bat
run.bat
```

## Estrutura

- `src/Main.java`: servidor HTTP local e integracao com a API
- `web/index.html`: interface do chat
- `run.bat`: compilacao e execucao rapidas

## Observacoes

- A chave de API nao esta no codigo e nao deve ser commitada.
- O endpoint usado eh `POST /v1/responses`.
- O script ja compila e executa com o modulo `jdk.httpserver` habilitado, o que evita problemas em JDKs mais novos como o 25.
- Se preferir outra porta, defina `PORT` antes de executar.
