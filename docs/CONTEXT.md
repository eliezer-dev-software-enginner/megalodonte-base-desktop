# Contexto do Projeto

## Estrutura
- JavaFX + Megalodonte (UI framework)

## Última alteração
- README "Releasing" agora cobre MSIX: a identidade `[microsoft_store]` do
  `packaging.toml` e o empacotamento no Windows (ou `--app-image` no Linux).
- README agora tem a seção "Releasing": instaladores (AppImage, DEB, MSI, Flatpak)
  vêm da biblioteca separada `megalodonte-packaging`, com comandos de instalação,
  comandos de `scripts/package.py`, requisitos por sistema e o workflow compartilhado.
- `RouteProps` now has an opt-in `fullScreen` flag for dedicated routes such as
  POS/kiosk screens. `LiveReload.applyRouteWindowMode` re-sends the route's mode
  from `Platform.runLater` after the stage is mapped, forcing a real property
  transition so the native window manager accepts it even with no saved state;
  the initial route, navigation and live reload restarts all end in the declared
  state.
- Live reload desktop: `ReloadAgent` habilitado por `megalodonte dev`, atualização de bytecode e rerender das janelas de `Context`/`ScreenManager`. Instâncias/State são preservados em alterações compatíveis; raízes e bytecode anteriores são recuperados em falha. Assinaturas síncronas de render são descartadas via `SubscriptionScope` do core atualizado. Limites e comandos em [LIVE_RELOAD.md](LIVE_RELOAD.md).
- README agora documenta o tratamento centralizado de exceções com `ErrorReporter.register(...)`, incluindo registro em log, retorno seguro à thread de UI para alertas e encaminhamento manual por `ErrorReporter.handle(...)`.
- Added Javadoc documentation to all project classes and relevant methods
- Translated remaining Portuguese comments to English (Animations.java, Context.java, KeyBind.java)
- Hospedeiro nativo por mensageria: diagnóstico e primeira etapa experimental em [NATIVE_MESSAGING.md](NATIVE_MESSAGING.md). Primeira etapa validada ao final (10 testes unitários e integração com duas janelas), publicada no Maven Local. Ainda sem integração transparente com aplicações existentes.
- CLI experimental: `megalodonte dev --native-host --worker-main ...` validado com inclusão/remoção de classe e campo novo, mantendo PID do hospedeiro e identidade de duas janelas. Exige API NativeWorker; o modo padrão não mudou.
- Publicação JitPack usa `GROUP` e `VERSION` fornecidos pelo ambiente apenas
  quando `JITPACK=true`; builds e publicações Maven Local preservam
  `megalodonte:megalodonte-base-desktop:1.0.0-beta`.
# Compilation-world clarification (2026-11-10)

- The proposed JSON messaging maps the complete project into the isolated build world; it is not an application-specific UI protocol.
- Initial requests contain a project manifest; subsequent requests contain file/token/symbol deltas. Responses contain status and compiled artifact metadata.
- Resources participate as content-addressed blobs. `.env` is hash-only and requires restart without exposing values.
- Token granularity improves change detection; Java compilation and runtime activation remain class/dependency granular.
- See `COMPILATION_WORLD.md` for the design and boundaries.
