# Android Drawable Preview & Completion

Android Studio plugin. Plugin ID: `com.testarossa.drawablepreview.completion`. License: [MIT](LICENSE).
Source: https://github.com/PearKMA/drawable-preview-plugin

Shows thumbnails of Android `drawable` / `mipmap` resources:

1. **Completion popup**: the lookup icon of `R.drawable.*`, `R.mipmap.*` (Java/Kotlin, including
   library/module `R` classes such as `com.lib.R.drawable.*`) and `@drawable/*`, `@mipmap/*` (XML)
   items is a 20px (HiDPI-aware) thumbnail, and the documentation panel next to the popup shows a
   128px preview with the file used, its intrinsic size and the available density variants.
2. **Project tree**: files in `res/drawable*/` and `res/mipmap*/` show a thumbnail instead of the
   default file icon (Project view, Android view, editor tabs, Recent Files, ...).

Supported: PNG, JPG, WebP (9-patch drawn as a plain image), `<vector>` drawables.
Other XML drawables (shape, selector, layer-list, adaptive-icon, ...) keep their default icon.

Target: Android Studio 2026.2.2 (build AI-262), `sinceBuild = 262`, no `untilBuild`.

## Build

Requires the local Android Studio at `/Applications/Android Studio.app` (path in `gradle.properties`,
`androidStudioPath`). No system JDK needed: use Studio's JBR 25.

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew buildPlugin     # -> build/distributions/drawable-preview-<version>.zip
./gradlew signPlugin      # -> build/distributions/drawable-preview-<version>-signed.zip
./gradlew test            # unit + light platform tests
./gradlew verifyPlugin    # Plugin Verifier against the local Android Studio
./gradlew runIde          # sandbox Android Studio with the plugin installed
```

## Install from disk

Android Studio → Settings → Plugins → ⚙ → *Install Plugin from Disk…* → pick
`build/distributions/drawable-preview-<version>-signed.zip` (or the unsigned zip) → restart.

## Signing and publishing

Signing key material is **not** in the repository. By default it is read from
`~/.config/jetbrains-plugin-signing/drawable-preview/` (`chain.crt`, `private.pem`, `password.txt`;
self-signed RSA 4096 certificate valid until 2036). Override with the environment variables
`CERTIFICATE_CHAIN_FILE`, `PRIVATE_KEY_FILE` and `PRIVATE_KEY_PASSWORD` / `PRIVATE_KEY_PASSWORD_FILE`
(e.g. on CI). Back these files up: updates of a published plugin should be signed with the same key.

```bash
./gradlew signPlugin verifyPluginSignature
```

Publishing to JetBrains Marketplace:

1. The first version must be uploaded by hand at plugins.jetbrains.com (*Upload plugin*), using the
   signed zip. It is reviewed by JetBrains before it becomes public.
2. Later versions: bump `pluginVersion` in `gradle.properties`, add a `## <version>` section to
   `CHANGELOG.md` (its bullet points become the plugin's change notes), then
   `PUBLISH_TOKEN=<token from plugins.jetbrains.com → My Tokens> ./gradlew publishPlugin`.

## Manual check (in `runIde`)

Open or create an Android project (e.g. *New Project → Empty Views Activity*), wait for Gradle sync.

- **Completion, Kotlin/Java**: in an Activity type `R.drawable.` or `R.mipmap.` and press
  Ctrl+Space. Items like `ic_launcher_foreground` (vector) and `ic_launcher` (WebP bitmaps) show
  thumbnails after the popup appears (icons fill in within a moment; the order of items is unchanged).
- **Side preview**: with the completion popup open press F1 / Ctrl+Q (or enable *Settings → Editor →
  General → Code Completion → Show the documentation popup in … ms* to have it open automatically);
  the panel follows the selected item and shows a 128px preview.
- **Completion, XML**: in a layout, `android:src="@drawable/"` → Ctrl+Space.
- **Project tree**: open `app/src/main/res/drawable` and `mipmap-*` in both the *Android* and
  *Project* views. PNG/WebP/vector files show thumbnails; shape/selector files keep the XML icon.
- **Invalidation**: edit a vector's `android:fillColor` and save; the tree icon updates. Changing a
  color in `values/colors.xml` refreshes vectors that use it.
- **Android view groups**: a resource with several densities (`ic_launcher (5)`) shows the
  thumbnail of the best density on the group node too.

## Design notes

| Concern | How |
|---|---|
| No decoding on the EDT | Completion: icons are computed in `LookupElement.getExpensiveRenderer()`, which the platform runs in a background read action after the popup is shown. Tree: `FileIconProvider` only reads the cache; misses are decoded on a 2-thread bounded pool, then one debounced `ProjectView.refresh()`. `ThumbnailService.renderIcon` refuses to run on the EDT. |
| Cache | Bounded LRU (1024 entries), key = path + VFS `modificationStamp` + pixel size. Unrenderable files are cached too. A `BulkFileListener` evicts changed/moved/deleted files; any change in `values*/*.xml` clears the cache (colors). |
| Completion integrity | `order="first"` contributor calls `runRemainingContributors` and re-passes every result in order, only wrapping matching items in a `LookupElementDecorator`. Non-drawable contexts return immediately. |
| Density | `DensitySelector`: default-config folders first (no `night`, `land`, locale, …), then xxhdpi, xhdpi, xxxhdpi, hdpi, none, anydpi, mdpi, nodpi, tvdpi, ldpi; lower `vNN` first. Candidates are tried in order until one renders (so `mipmap-anydpi-v26` adaptive icons fall back to the bitmaps). |
| WebP | JBR's ImageIO has no WebP reader. The bundled `intellij.webp` plugin registers one (native libwebp); this plugin declares it as an optional dependency and uses plain `ImageIO.read`. |
| Vectors | `VdPreview.getPreviewFromVectorXml` (sdk-common). `@color/x` is resolved through the module's resources; framework `black/white/transparent` from a table; `?attr/…` and unresolvable colors become grey `#757575`; `@dimen/…` becomes `24dp`. |
| DumbAware | Contributor and icon provider are `DumbAware`; resource repositories don't need indexes. |
| Android view groups | Android's group node for density variants sets its own icon, so `ResourceGroupNodeDecorator` (a `ProjectViewNodeDecorator`, detected structurally, no internal class) decorates it. Single files use `FileIconProvider`. Before refreshing, `IconDeferrer.clearCache()` drops stale deferred file icons. |
| Unstable APIs | Isolated in `android/AndroidResourceBridge.kt` (see below). |

### Android plugin APIs used (all in `AndroidResourceBridge`)

- `org.jetbrains.android.facet.AndroidFacet.getInstance(...)`
- `com.android.tools.idea.res.StudioResourceRepositoryManager.getAppResources(facet)` (internal)
- `com.android.tools.idea.util.toVirtualFile(PathString)` (internal)
- `ResourceItem`, `ResourceNamespace`, `ResourceType` (sdk-common / layoutlib-api, public tooling libs)

Every call is guarded: a `LinkageError` after a Studio update logs one warning and disables
previews instead of breaking completion or the project view.
`VdPreview` (sdk-common) is used directly from `ThumbnailRenderer`.

## Plugin Verifier

`./gradlew verifyPlugin` against AI-262.10968.63.2622.17032966: **Compatible**, no internal API usages.
Reported and expected:
- *2 usages of experimental API*: `LookupElementDocumentationTargetProvider` (platform `@Experimental`),
  the only hook for documentation of a completion item in the new documentation API.
- *2 usages of deprecated API*: `ProjectViewNodeDecorator.decorate(PackageDependenciesNode, ColoredTreeCellRenderer)`
  is a deprecated default method; the Kotlin compiler emits a bridge for it in `ResourceGroupNodeDecorator`.
  Our code neither overrides nor calls it. The verifier log prints many
`Layout component '…' has some nonexistent 'classPath' elements` warnings: they describe the
Android Studio installation's own product layout (modules absent from this AS build), not this plugin.

## Known limitations

- Shape, selector, layer-list, inset, bitmap/nine-patch XML wrappers, `adaptive-icon`, animated
  vectors: not rendered (default icon).
- Theme attributes (`?attr/colorPrimary`, `?colorControlNormal`) are not resolved: drawn grey.
  Tinted icons therefore appear grey. Night-mode colors are not used.
- Color state lists (`@color/x` pointing to a `<selector>`) render grey.
- 9-patch borders are drawn as part of the image.
- Completion: only the `R.<type>.` qualifier form is recognised. Statically imported
  `drawable.x` / `import ...R.drawable` forms do not get thumbnails.
- Framework resources (`@android:drawable/…`, `android.R.drawable.…`) are not previewed.
- WebP needs the bundled *WebP* plugin enabled (it is by default).
- The side preview replaces Android Studio's own documentation for drawable completion items.
- Bitmaps larger than 16 MB are skipped.
