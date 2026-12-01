# WAplusXposed

Módulo Xposed moderno para o WhatsApp. Interface Compose organizada em
categorias (Privacidade, Customização, Mídia, Utilidades, Props) com um
registro de features expansível — cada feature descoberta do WhatsApp vira
um toggle no menu e um hook na parte Xposed.

## Stack

| Componente         | Versão              |
| ------------------ | ------------------- |
| Android Gradle     | 8.7.3               |
| Kotlin             | 2.1.0               |
| compileSdk         | 35                  |
| minSdk             | 28                  |
| Compose BOM        | 2024.12.01          |
| Material3          | via BOM             |
| Xposed API         | 82 (clássica, LSP)  |

## Estrutura

```
app/
├── libs/api-82.jar                   # Xposed classic API (compileOnly)
├── src/main/
│   ├── AndroidManifest.xml
│   ├── assets/xposed_init            # entry point do LSPosed clássico
│   ├── java/com/waplus/xposed/
│   │   ├── WaPlusApp.kt              # Application
│   │   ├── MainActivity.kt           # setContent com AppShell
│   │   ├── ui/
│   │   │   ├── theme/                # cores, tipografia, M3 dark
│   │   │   ├── nav/AppShell.kt       # bottom nav + páginas
│   │   │   ├── components/           # cards, toggle row, app pill
│   │   │   ├── home/                 # status do módulo
│   │   │   ├── features/             # a tela do screenshot
│   │   │   └── settings/
│   │   ├── data/
│   │   │   ├── features/             # Feature, Category, Section, Registry, Prefs
│   │   │   ├── apps/                 # TargetApp (WA / WA Business)
│   │   │   └── module/               # ModuleStatus
│   │   └── xposed/
│   │       ├── XposedEntry.kt        # IXposedHookLoadPackage
│   │       ├── HookRegistry.kt       # ponte feature → hook
│   │       ├── XposedPrefs.kt        # XSharedPreferences wrapper
│   │       └── hooks/                # hooks por feature
│   └── res/                          # strings, themes, launcher icon
```

## Como adicionar uma feature nova

1. Adicione o enum em `Feature.kt` com key, título, descrição, categoria e seção.
2. Adicione a string correspondente em `res/values/strings.xml`.
3. (Se tiver hook real) crie uma classe em `xposed/hooks/` que implemente
   `FeatureHook` e registre em `HookRegistry.register(...)`.
4. Pronto — ela aparece sozinha na categoria certa.

## Build

```
./gradlew :app:assembleDebug
```

APK em `app/build/outputs/apk/debug/`.

## Instalação

1. Instale o APK em um device com root + LSPosed (ou framework compatível).
2. No LSPosed, habilite o módulo **WAplus**.
3. Marque **WhatsApp** (e/ou **WhatsApp Business**) no escopo.
4. Force stop e reabra o WhatsApp.

## Disclaimer

Este projeto é uma modificação de terceiros, não é oficial nem endossado pela
WhatsApp LLC / Meta. Usar módulos Xposed pode violar os Termos de Serviço do
WhatsApp. Use por sua conta e risco.
