# FlexDroid

Módulo Xposed (LSPosed) para Android com root que permite criar **patches** para
qualquer app sem programar: você escolhe um método do app e altera o valor de
retorno ou os argumentos dele em tempo de execução.

## Como funciona

1. **Novo patch** – escolha o app alvo e dê um nome ao patch.
2. **Adicionar units** – na primeira vez o FlexDroid processa o APK inteiro do
   app (todas as classes e métodos) e salva o resultado em
   `files/extracted/<pacote>`; depois disso a lista abre na hora, até o app ser
   atualizado. Busque a classe, toque nela, marque os métodos e toque em
   “Adicionar”. Cada método vira uma *unit*.
3. **Editar a unit** – para o retorno e para cada argumento, escolha entre não
   alterar, definir um valor ou `null`. Em métodos `void` dá para anular o método
   (ele não executa).
4. **Ativar** – ligue o interruptor do patch e reinicie o app alvo.

Tipos que aceitam valor: `boolean`, `byte`, `short`, `char`, `int`, `long`,
`float`, `double`, as classes equivalentes (`Integer`, `Boolean`…), `String` e
`CharSequence`. Os demais objetos só aceitam `null`.

## Mais funções

- **Interruptor por unit:** cada unit do patch pode ser desligada sem ser removida.
- **Busca única:** na tela de classes, a mesma busca traz as classes e, a
  partir de duas letras, os métodos do app inteiro com aquele nome.
- **Compartilhar, importar e duplicar:** o menu do patch envia o patch como
  texto; "Importar patch", na aba Ajustes, recebe esse texto.

- **Abas:** Patches, Log (ao vivo, com root) e Ajustes.
- **Mais valores sem código:** além de texto, número e `null`, um retorno pode
  ser um dos argumentos, o próprio objeto, uma lista/conjunto/mapa/array vazio
  ou uma constante de enum.
- **Descrição e autor:** em "Nome e detalhes", no menu do patch.
- **Gestos:** deslize uma unit para remover; segure e arraste para reordenar.
- **Patches do sistema:** "Sistema Android" aparece no topo da lista de apps.
  Vale só após reiniciar o aparelho, e um patch errado pode impedir a
  inicialização (recupere pelo modo de segurança do Magisk).

## Nuvem

A aba Nuvem lista patches publicados por outras pessoas; "Publicar na nuvem",
no menu do patch, envia o seu. Um patch baixado chega desligado e, se tiver
código, o código é mostrado antes de baixar.

Baixar não precisa de conta. Para publicar, atualizar ou apagar os seus
patches, crie uma conta com e-mail e senha em Ajustes.

A nuvem usa um projeto Firebase (Firestore e login por e-mail e senha). As regras de
segurança estão em `firestore.rules`.

## Métodos herdados e monitor

- **Só para uma classe:** ao subir para a superclasse (linha "↑ Superclasse") e
  adicionar um método de lá, a unit já vem limitada à classe de onde você saiu.
  Assim dá para bloquear o método herdado só naquela classe, sem afetar as
  outras que usam a mesma superclasse. O campo fica em "Quando aplicar".
- **Registrar chamadas no log:** liga um registro de cada chamada do método
  (classe do objeto e argumentos), visível na aba Log. Serve para
  descobrir qual método o app usa, sem escrever código.

## Units com código

O código é o último recurso, para o que as opções acima não resolvem; por isso
a seção fica recolhida em "Avançado".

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
- O root é usado para reiniciar o app alvo e para mostrar o log dos hooks
  (menu da tela inicial). A injeção do código no app alvo continua sendo feita
  pelo LSPosed: root sozinho não troca métodos de outro app em execução.
- O app alvo precisa estar no escopo do módulo no LSPosed. O FlexDroid pede o
  escopo ao criar o patch; se o pedido não aparecer, marque o app manualmente.

## Limitações e como o app lida com elas

- **Aplicação na inicialização:** os hooks são instalados quando o app alvo
  inicia. Ao ligar ou desligar um patch na tela inicial, o FlexDroid reinicia o
  app alvo sozinho (precisa de root; se o app estiver fechado, nada é feito).
  Depois de editar units, use "Reiniciar o app alvo" no menu do patch.
- **Código nativo:** métodos `native` declarados em Java (JNI) aparecem na
  lista marcados como "nativo (JNI)" e podem ser alterados como os outros.
  Funções internas das bibliotecas `.so`, sem declaração em Java, ficam de fora.
- **Apps ofuscados:** nomes como `a.b.c` mudam a cada atualização do app. A
  tela do patch confere as units com a versão instalada e marca as que não
  existem mais; essas precisam ser escolhidas de novo.
- **Classes carregadas depois:** units de classes que ainda não existem na
  inicialização (módulos, plugins) ficam em espera e são aplicadas quando o app
  carrega a classe. Código baixado da internet não aparece no navegador de
  classes, porque não está no APK.

## Compilar

O APK é gerado pelo GitHub Actions a cada push (workflow **Build**); baixe o
artefato `FlexDroid-debug` na página da execução. Localmente:

```
./gradlew assembleDebug
```
