# Open Vehicle Diagnostic

Clean-room Android replacement project based on the licensed feature and architecture
inventory in the parent workspace.

Current milestone:

- Landscape home shell
- Searchable catalog of all 51 recovered service families
- Service details and high-risk classification
- Dynamic diagnostic page contract
- Safe simulated procedure runtime
- Legacy ComboRecord folder import and viewing
- Legacy-compatible ComboRecord export for diagnostic grid pages
- Read-only external VAG data-pack validation and version discovery

No vehicle, adapter, JNI, native library, or network command is used in this
milestone.

## ComboRecord

Open **Records** from the home screen and choose either a timestamped record
folder or its parent folder. Android remembers access through the Storage
Access Framework, so the app does not request broad storage permissions.

The simulator's final grid page exposes **Export ComboRecord**. Exports use the
legacy `combo_info.dat` and `combo_data.dat` encoding and are written to a new
timestamped folder. Imported bundles are never overwritten.

## Build

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat assembleDebug
```

The debug APK is generated under `app\build\outputs\apk\debug`.
