# FlexDroid

Módulo Xposed (LSPosed) para Android com root que permite criar **patches** para
qualquer app sem programar: você escolhe um método do app e altera o valor de
retorno ou os argumentos dele em tempo de execução.

## Como funciona

1. **Novo patch** – escolha o app alvo e dê um nome ao patch.
2. **Adicionar units** – o FlexDroid lê as classes direto do APK do app; busque a
   classe, toque nela e escolha o método. Cada método escolhido vira uma *unit*.
3. **Editar a unit** – para o retorno e para cada argumento, escolha entre não
   alterar, definir um valor ou `null`. Em métodos `void` dá para anular o método
   (ele não executa).
4. **Ativar** – ligue o interruptor do patch e reinicie o app alvo.

Tipos que aceitam valor: `boolean`, `byte`, `short`, `char`, `int`, `long`,
`float`, `double`, as classes equivalentes (`Integer`, `Boolean`…), `String` e
`CharSequence`. Os demais objetos só aceitam `null`.

## Units com código

No editor de cada unit há um campo **Código (Java)**. O que você escrever ali é
o corpo de um método que roda antes do método original, interpretado pelo
BeanShell dentro do app alvo:

```java
// encerra o método sem executar o original
if ("receipt".equals(arg0.tag)) return;
```

- `args`, `arg0`, `arg1`… são os argumentos; `self` é o objeto (ou `null` em
  métodos `static`). Campos e métodos privados podem ser acessados.
- Um `return` encerra o método com aquele valor e o original não executa. Sem
  `return`, o original executa normalmente.
- `hook.callOriginal()` executa o original e devolve o resultado;
  `hook.log(x)` escreve no logcat (tag `FlexDroid`); `hook.findClass("nome")`
  carrega uma classe do app.
- `global.nome = valor` guarda um valor que as outras units do mesmo patch
  enxergam (útil para um interruptor compartilhado).
- Não dá para declarar classes (`class Foo { }`); use variáveis `global`.
- Se o código falhar durante a execução, o erro vai para o logcat e o método
  original executa.

## Requisitos

- Android 9 ou superior com root.
- Um framework Xposed com a API moderna (libxposed 101+), como o LSPosed atual.
- O app alvo precisa estar no escopo do módulo no LSPosed. O FlexDroid pede o
  escopo ao criar o patch; se o pedido não aparecer, marque o app manualmente.

## Limitações

- As alterações valem quando o app alvo inicia: depois de mudar um patch,
  reinicie o app (menu do patch → “Reiniciar o app alvo”, ou forçar parada).
- Só métodos de código Java/Kotlin (dex). Código nativo fica de fora.
- Apps ofuscados mostram nomes como `a.b.c`, e esses nomes podem mudar a cada
  atualização do app, o que quebra o patch.
- Classes carregadas depois da inicialização (plugins, dex baixado) não são
  encontradas.

## Compilar

O APK é gerado pelo GitHub Actions a cada push (workflow **Build**); baixe o
artefato `FlexDroid-debug` na página da execução. Localmente:

```
./gradlew assembleDebug
```

## Créditos e licença

A estrutura do projeto (Gradle, integração com libxposed/YukiHookAPI) parte do
[WaEnhancer](https://github.com/Waenhancer-Dev/WaEnhancer). A ideia vem do Flex,
tweak para iOS de John Coates. Licença GPL-3.0, veja `LICENSE`.
