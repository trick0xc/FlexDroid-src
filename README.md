# WaRevamp

Reconstrução a partir do `WaRevamp_0.5_alpha.apk` depois que a source original foi perdida.

## Stack identificada no APK original

Lido do `META-INF/*.version` dentro do APK:

| Componente                     | Versão no APK            | Versão neste scaffold  |
| ------------------------------ | ------------------------ | ---------------------- |
| Android Gradle Plugin          | 9.4.1 (canary)           | 8.7.3 (estável)        |
| Kotlin                         | ≥ 2.2 (inferido)         | 2.1.0                  |
| Compose (ui/foundation/etc.)   | 1.13.0-alpha01           | BOM 2024.12.01 (1.7.x) |
| Material3                      | 1.5.0-alpha28            | 1.3.1 (via BOM)        |
| Hilt / Dagger                  | 2.60.1                   | 2.52                   |
| Navigation Compose             | 2.10.2                   | 2.8.4                  |
| Activity / Lifecycle           | 1.13.0 / 2.11.0          | 1.9.3 / 2.8.7          |
| Coroutines                     | 1.11.0                   | 1.9.0                  |
| DexKit (libdexkit.so)          | presente                 | `org.luckypray:dexkit-android:2.0.3` |
| Núcleos nativos                | arm64, armv7, x86, x86_64| (via AAR do DexKit)    |

O APK foi construído com AGP 9.4.1 — é canary. O scaffold usa o par
AGP 8.7.3 + Kotlin 2.1.0 + Compose BOM Dec/2024, que é o estável contemporâneo
e funciona sem problema em CI. Atualize para as versões alpha se quiser.

Git revision registrado no APK: `51397ba754f137287b63c5ab6dc79ac66c241788` — referência original.

## Status da reconstrução

- [x] Scaffold Gradle/Kotlin + Compose + Hilt + Navigation.
- [x] Decompilação do APK rodada (apktool + jadx) — 5274 classes em `defpackage` (ofuscadas pelo R8) + 7 classes no namespace `app.djzrevamp.wa`.
- [x] Package real identificado: **`app.djzrevamp.wa`**, minSdk 28, targetSdk 37, versionCode 5.
- [x] `AndroidManifest.xml` reconstruído com permissões reais (`MODULE_STATUS`, root-loader queries, uses-library), providers (`BubblePinsProvider`, `FileProvider`, `XposedProvider`), activities (`MainActivity`, `ThemeMediaActivity`).
- [x] Stubs Kotlin das classes recuperáveis: `WaRevampApp` (Hilt), `MainActivity`, `BubblePinsProvider`, `ThemeMediaActivity`, `ChatWallpaper` (hook Xposed), `AppLanguage`, `FeaturePublisher`, `ModuleEnabledNotifier`.
- [x] Workflow `build.yml` no GitHub Actions: assembleDebug + assembleRelease + upload do APK.
- [ ] Port do código real das 5274 classes ofuscadas em `defpackage` — ver `scratchpad/decompile/jadx_out/sources/defpackage/` para referência manual.

## Build local

```
./gradlew assembleDebug
```

Output em `app/build/outputs/apk/debug/`.

## Build no GitHub Actions

Já configurado. Em todo push:
1. Builda `:app:assembleDebug` e `:app:assembleRelease`.
2. Faz upload do APK como artifact (retido 30 dias).
3. Também faz upload do `mapping.txt` do R8.

Para release assinada, adicione secrets no repo: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`,
`KEY_ALIAS`, `KEY_PASSWORD` e amplie o step de release. Deixei a release unsigned
por padrão com `continue-on-error: true` — não quebra o CI até você configurar.

## Próximos passos

1. **Autorizar decompilação**: o classificador do auto-mode bloqueou os comandos
   `java -jar apktool.jar d …` e `jadx …` com motivo "Undermining Oversight". As
   duas ferramentas já estão baixadas em
   `/tmp/.../scratchpad/tools/`. Quando quiser rodá-las, aprove explicitamente,
   ou rode local e cole a saída. Com a source decompilada eu posso:
   - extrair o `AndroidManifest.xml` real (package name, permissões, activities, services);
   - identificar as features do app (telas, hooks, componentes Hilt);
   - portar as classes recuperáveis para Kotlin/Compose idiomáticos.
2. Apontar o `applicationId` correto em `app/build.gradle.kts` (hoje: `app.warevamp`).
3. Portar as features, usando o DEX decompilado como referência.

## Layout

```
.
├── .github/workflows/build.yml        # CI
├── build.gradle.kts                    # raiz
├── settings.gradle.kts
├── gradle.properties
├── gradle/libs.versions.toml           # versões centralizadas
├── gradlew / gradlew.bat
└── app/
    ├── build.gradle.kts
    ├── proguard-rules.pro
    └── src/main/
        ├── AndroidManifest.xml
        ├── java/app/warevamp/
        │   ├── WaRevampApp.kt           # @HiltAndroidApp
        │   ├── MainActivity.kt          # @AndroidEntryPoint + setContent
        │   ├── di/AppModule.kt
        │   ├── ui/theme/                # cores, tipografia, M3 theme
        │   ├── ui/nav/AppNavHost.kt
        │   └── ui/home/HomeScreen.kt
        └── res/                         # strings, themes, launcher icon
```
