@echo off
setlocal

if "%OPENAI_API_KEY%"=="" (
  echo A variavel OPENAI_API_KEY nao esta definida.
  set /p OPENAI_API_KEY=Digite sua chave OpenAI para este teste: 
  if "%OPENAI_API_KEY%"=="" (
    echo Chave vazia. Encerrando.
    exit /b 1
  )
)

if not exist out mkdir out

javac --add-modules jdk.httpserver -d out src\Main.java
if errorlevel 1 exit /b 1

java --add-modules jdk.httpserver -cp out Main
