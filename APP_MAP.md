# Legacy Diagnostic App Map

This map describes the recovered `MAIN_APP` V10.13, `DIAG_APP` V10.37, and the
external manufacturer libraries. Solid arrows are visible navigation. Dashed arrows
are data, launch, or native-code connections.

## Whole system

```mermaid
flowchart LR
    USER["User"] --> HOME["MAIN_APP Home"]

    subgraph MAIN["MAIN_APP - com.imsd.pd5x"]
        HOME --> DIAGSEL["Diagnostics<br/>vehicle/brand selection"]
        HOME --> SERVICE["Service<br/>51 service categories"]
        HOME --> DATA["User Data"]
        HOME --> SETTINGS["Settings"]
        HOME --> HISTORY["Vehicle History"]
        HOME --> SUPPORT["Support"]
        HOME --> ABOUT["About"]
        HOME --> UPDATE["Updates / Account"]
        HOME --> UNINSTALL["Uninstall software"]
    end

    DIAGSEL -. "launch package" .-> PERMISSION
    SERVICE -. "select service + brand" .-> PERMISSION

    subgraph DIAG["DIAG_APP - com.imsd.diagur5x"]
        PERMISSION["Permission / device check"] --> PROCEDURE["Dynamic diagnostic procedure"]
        PROCEDURE --> LIVE["Live data stream"]
        PROCEDURE --> DTC["DTC screens"]
        PROCEDURE --> REPORT["Record / PDF / feedback"]
    end

    PROCEDURE -. "JniHandler" .-> JNI["libDiagJNI.so"]
    LIVE -. "dataStreamAction" .-> JNI
    JNI -. "load selected module" .-> BRAND["Manufacturer library<br/>libVag.so / libBmw.so / etc."]
    BRAND -. "menus, page blocks,<br/>commands, values, units" .-> JNI
    JNI -. "native page data" .-> PROCEDURE
```

## MAIN_APP home

The home screen is a two-page carousel.

```mermaid
flowchart TD
    ROOT["MainHostFragment<br/>two swipeable home pages"]

    ROOT --> H1["Home page 1"]
    H1 --> HD["Diagnostics"]
    H1 --> HS["Service"]
    H1 --> HU["User Data"]
    H1 --> HP["Software Updates"]
    H1 --> HSET["Settings"]
    H1 --> HV["Vehicle History"]

    ROOT --> H2["Home page 2"]
    H2 --> HSUP["Support"]
    H2 --> HAB["About"]
    H2 --> HUN["Uninstall"]

    HD --> DSEL["Brand / region / diagnostic package selection"]
    HS --> SCAT["Service category grid"]
    HU --> UDATA["Images, playback, manuals, codes, DLC, reports"]
    HP --> LOGIN["Account / registration / update list"]
    HSET --> SETLIST["System settings"]
    HV --> VH["Saved vehicle sessions"]
    HSUP --> LOGS["Select logs and submit feedback"]
    HAB --> VER["Product, serial, firmware and app versions"]
    HUN --> PACKAGES["Select installed software to remove"]
```

`MT_PRO_MINI` changes the home slightly: Service may be replaced by Uninstall on
page 1, and page 2 contains fewer options.

## MAIN_APP navigation

```mermaid
flowchart LR
    HOME["Home"]

    HOME --> DIAGNOSTICS["Diagnostics"]
    DIAGNOSTICS --> REGION["Region tabs and search"]
    REGION --> BRAND["Vehicle brand/package"]
    BRAND -. "launch" .-> DAPP["DIAG_APP"]
    DIAGNOSTICS --> UPGRADE["Update software"]

    HOME --> SERVICE["Service"]
    SERVICE --> CATEGORY["Choose service category"]
    CATEGORY --> BRAND2["Choose supported brand/software"]
    BRAND2 --> WARNING["Risk warning when required"]
    WARNING -. "launch" .-> DAPP

    HOME --> USERDATA["User Data"]
    USERDATA --> IMAGES["Images"]
    IMAGES --> IMAGEVIEW["Large image viewer"]
    USERDATA --> PLAYBACK["Recorded data playback"]
    USERDATA --> MANUALS["User manuals"]
    MANUALS --> PDF["PDF viewer"]
    USERDATA --> FCODE["Fault-code lookup"]
    USERDATA --> DLC["DLC location"]
    USERDATA --> REPORTS["Diagnostic reports"]
    REPORTS --> PDF

    HOME --> SETTINGS["Settings"]
    SETTINGS --> PRIVACY["Privacy policy"]

    HOME --> QUICK["Quick links"]
    QUICK --> WEB["Embedded web page"]
    QUICK --> ADDLINK["Add custom link"]

    HOME --> SHOP["Workshop"]
    SHOP --> WORKINFO["Workshop information"]
    SHOP --> CUSTOMERS["Customer manager"]
    CUSTOMERS --> ADDCUSTOMER["Add customer / vehicle"]
    CUSTOMERS --> CUSTOMER["Customer details"]
    CUSTOMER --> NOTES["Vehicle notes"]
    SHOP --> VEHICLES["Vehicle history"]
    VEHICLES --> SESSION["History details"]
    SESSION --> UPGRADE

    HOME --> SUPPORT["Support"]
    SUPPORT --> FEEDBACK["Feedback"]
    FEEDBACK --> IMAGES
    FEEDBACK --> LOGIN["Login"]

    LOGIN --> REGISTER["Register"]
    LOGIN --> STORE["Software store"]
    LOGIN --> UPGRADE
    REGISTER --> PRIVACY

    STORE --> ORDERS["Order list"]
    STORE --> CHECKOUT["Purchase selection"]
    CHECKOUT --> PAY["Payment web page"]
    PAY --> SUCCESS["Success"]
    PAY --> CANCEL["Cancelled"]
    PAY --> FAILED["Failed"]
    SUCCESS --> UPGRADE
```

## MAIN_APP page catalog

| Page | What appears on it | Options / result |
|---|---|---|
| Home page 1 | Large feature tiles and update count | Diagnostics, Service, User Data, Updates, Settings, Vehicle History |
| Home page 2 | Secondary feature tiles | Support, About, Uninstall |
| Diagnostics | Region tabs, software grid, search | Search packages, choose region/brand, launch installed diagnostic package, update missing software |
| Service | Paged service grid with icons | Choose one of 51 service families, then select supporting vehicle software |
| Risk Warning | Timed warning and confirmation | Cancel or confirm hazardous EPB, SAS, ECU reset, immobilizer, odometer, transmission, radar/camera, or cruise-control work |
| User Data | Six category tiles | Images, Playback, User Manual, Fault Code, DLC Location, Reports |
| Images | Image grid, selection controls | Open full-size image, select all, delete, attach to feedback |
| Playback | Recorded diagnostic/data-stream groups | Open and replay saved recordings |
| User Manual | Installed PDF/manual list | Open selected manual in PDF viewer |
| Fault Code Lookup | Six code wheels plus code display | Build a DTC, view definition, history, web search, or local-file search |
| DLC Location | Connector-location reference | View diagnostic connector location information |
| Reports | Saved report list | Select, delete, or open PDF reports |
| Settings | Left option list and right detail panel | Configure the 13 settings listed below |
| Quick Links | Built-in and custom links | Open web page or add a custom name/URL |
| Support | Diagnostic log list with checkboxes | Select all, delete, choose logs, continue to feedback |
| Feedback | Description and attachments | Attach logs/images and submit support feedback; login may be required |
| Workshop | Three large choices | Workshop information, Customer Manager, Vehicle History |
| Customer Manager | Customer list | Add customer, open customer, edit vehicles, delete vehicle, add notes |
| Vehicle History | Saved vehicle/session list | Filter/open session; inspect DTC and report details; update software |
| Store | Purchasable software list | Select all, view orders, purchase selected products |
| Checkout | Selected products and total | Remove selection, confirm purchase, proceed to payment |
| Account / Login | Serial number, code, Wi-Fi status | Authenticate, connect Wi-Fi, register, open store or updates |
| Register | Serial, code, email, username, phone, organization, site, address | Accept privacy policy and submit registration |
| About | Device/app information list | Product, serial, firmware, DIAG_APP version, MAIN_APP V10.13, Android/build details |
| Uninstall | Installed package list | Select and remove diagnostic software |

## All named MAIN_APP destinations

| Destination | Purpose |
|---|---|
| MainHostFragment | Two-page home carousel and root navigation |
| DiagnosticsFragmentR | Diagnostic region tabs, package search, and software selection |
| ServiceFragment | Paged service-category launcher |
| UserDateFragment | User-data category hub |
| UserDataImageFragment | Browse, select, delete, and attach saved images |
| LargeViewFragment | Full-size image viewer |
| SettingsFragment | Settings list and detail panel |
| UserDataMediaFragment | Browse and manage saved media |
| DCLocationFragment | Diagnostic connector location reference |
| UserManualFragment | Installed manual list |
| PdfViewFragment | Manual/report PDF viewer |
| ReportFragment | Saved diagnostic-report manager |
| UserDataPBackFragment | Saved data playback hub |
| FaultCodeLookupFragment | Construct and search diagnostic trouble codes |
| FaultCodeInfoFragment | Display fault-code definition/information |
| FaultCodeHistoryFragment | Previously searched or stored fault codes |
| FaultCodeDetailFragment | Detailed selected history record |
| QuickLinkFragment | Built-in and user-defined web shortcuts |
| QuickLinKWebFragment | Embedded web browser |
| QuickLinkAddFragment | Add custom shortcut name and URL |
| SupportFragment | Select and manage diagnostic logs |
| FeedbackFragment | Submit description, logs, and image attachments |
| ShopInfoFragment | Workshop/customer/history hub |
| WorkShopInfoFragment | View or edit workshop information |
| VehicleHistoryFragment | Saved vehicle and diagnostic sessions |
| VehicleHistoryDetailFragment | DTC/report details for a selected session |
| CustomerInfoFragment | Customer list and customer selection |
| CustomerAddFragment | Add customer and vehicle records |
| CustomerItemInfoFragment | Edit a selected customer and vehicles |
| CustomerDscNoteFragment | Add or edit vehicle/customer notes |
| AboutFragment | Product, device, firmware, and version information |
| VideoFilesFragment | Entry point for captured image/video files |
| VideoScopeMFragment | Video-scope camera display and capture |
| UninstallFragment | Remove installed diagnostic packages |
| LoginFragment | Device/account authentication and Wi-Fi setup |
| RegisterFragment | Create account and submit user/organization details |
| UpgradeNewFragment | Download and install available software updates |
| PrivacyPolicyFragment | Display privacy terms |
| StoreFragment | Select purchasable diagnostic software |
| OrderListFragment | View purchase/order history |
| ProceedToPaymentFragment | Review selected products and total |
| PayWebViewFragment | Hosted payment flow |
| PaymentSuccessFragment | Confirm purchase and continue to updates |
| PaymentCancelFragment | Report cancelled payment |
| PaymentFailedFragment | Report failed payment and allow retry/back |

## Settings options

```mermaid
mindmap
  root((Settings))
    USB mode
      Change USB operating mode
    Units
      Measurement unit selection
    Language
      App and diagnostic language
    Data log
      Enable or disable diagnostic logging
    Wi-Fi
      Opens Android Wi-Fi settings
    Date and time
      Opens Android date settings
    Brightness
      Screen brightness control
    Screen sleep
      1 minute
      2 minutes
      5 minutes
      10 minutes
      15 minutes
    Vehicle sorting
      Vehicle display/sort preference
    Restore user profiles
      Reset user configuration
    Factory settings
      Full factory reset path
    Screenshot switch
      Enable or disable screenshots
    Privacy policy
      View policy
```

## Service options

The Service page exposes these 51 top-level families. Availability below each family
depends on the selected manufacturer module, model, ECU, and installed data.

| Group | Options |
|---|---|
| Routine maintenance | Oil Reset, EPB, BMS, TPMS Reset, DPF, GPF, AdBlue, NOX Sensor Reset, Oxygen Sensor |
| Brakes and stability | ABS Bleeding, Body Stability Control, SAS, Air Suspension |
| Engine and emissions | Engine Control, Engine Correction, EGR, ETC, Engine Idle, Engine Cylinder, Cylinder Misfire Check, Cylinder Shutoff Test, Crankshaft Learning, Fuel Pump, Turbocharger, Electronic Water Pump |
| Transmission and drivetrain | Transmission Control, Clutch |
| Safety and security | Air-Bag Reset, Seat Belt, Immobilizer, Control Unit Reset |
| Driver assistance | Radar/Camera, Cruise Control System, Speed Limit Assist, Rain Light Sensor, Head Lamp, Head-Up Display |
| Body and comfort | Air Conditioner, Air Filter Control, Door, Door-Window-Roof, Seat, Automatic Start Stop |
| Coding and identity | Injector Coding, ODO Meter Reset, Mileage Verification, VIN Verification, Vehicle Setup, Language Setting |
| Electric vehicles | High Voltage Battery |
| Other | Miscellaneous |

Example VAG routines found inside `libVag.so` include:

- Electronic parking-brake pad replacement
- ABS brake bleeding and return-flow bleeding
- G85 steering-angle sensor calibration
- Battery adaptation, replacement, and checks
- Oil-service adaptation
- DPF and OPF service regeneration

## DIAG_APP launch and page flow

```mermaid
flowchart TD
    START["MAIN_APP launches DIAG_APP"] --> CHECK["PermissionCheckActivity"]
    CHECK --> DEVICE["Read device info<br/>powerupInit / reset check"]
    DEVICE --> LAUNCH["Select manufacturer data<br/>DiagLaunch"]
    LAUNCH --> PROC["DiagnosisLandscapeActivity"]

    PROC --> MENU["Native menu/list page"]
    PROC --> MESSAGE["Instruction or warning page"]
    PROC --> INPUT["Text, number, dropdown or keyboard input"]
    PROC --> IMAGE["Image or HTML reference"]
    PROC --> PROGRESS["Progress / status page"]
    PROC --> OPPATH["Operation-path breadcrumb"]
    PROC --> BUTTONS["Native-defined action buttons"]
    PROC --> STREAM["Live Data Stream"]
    PROC --> RECORDS["Saved records"]
    PROC --> PDF["PDF/report output"]

    MENU --> RESPONSE["User selection"]
    INPUT --> RESPONSE
    BUTTONS --> RESPONSE
    RESPONSE -. "inputResult / lowleveluiresult" .-> JNI["JniHandler + libDiagJNI.so"]
    JNI -. "call manufacturer routine" .-> MODULE["Selected libMakeSo module"]
    MODULE -. "next page / values / units" .-> JNI
    JNI -. "nativeGetByteArray<br/>readTextById<br/>readUnitBySblk" .-> PROC
```

## Dynamic procedure page

`DiagnosisLandscapeActivity` is the central procedure renderer. A manufacturer
library can populate these areas without adding a new Android activity:

| Dynamic block | Visible behavior | Backend connection |
|---|---|---|
| Title | Procedure or ECU title | Native page data |
| Description | Instructions, warnings, results | `readTextById` and native byte array |
| Menu/list/grid | ECU, function, or answer choices | Selection returned through `inputResult` |
| Buttons | Continue, OK, Yes/No, Start, Stop, custom actions | `lowleveluiresult` / `inputResult` |
| Input | Text/numeric input, dropdown, custom keyboard | Value sent to native routine |
| Progress | Name, percentage, status text | Native routine/tick updates |
| Operation path | Current menu/procedure breadcrumb | `getMenuPath` |
| Image/HTML | Procedure illustration or formatted instructions | Native file/page reference |
| Freeze/indicator area | Multi-page or frozen state indicators | `pageDrawOver` |

## Live data page

```mermaid
flowchart LR
    DS["Live Data Stream"] --> LIST["Value list"]
    DS --> GRAPH["Individual graphs"]
    DS --> MERGE["Merged graph"]
    DS --> SEARCH["Search parameters"]
    DS --> TOP["Move selected to top"]
    DS --> FREEZE["Freeze current frame"]
    DS --> RECORD["Start/stop recording"]
    DS --> FLAGS["Add record flags"]
    DS --> PAGE["Page up/down"]
    DS --> SCALE["Set Y scale / zoom"]
    DS --> CLEAR["Clear graph data"]

    LIST -. "selected parameter IDs" .-> ACTION["JniHandler.dataStreamAction"]
    ACTION -. "current values and units" .-> LIST
    RECORD --> SAVED["Saved data-stream file"]
    SAVED --> REVIEW["Record review"]
```

Live Data controls include show selected, graph merge, move to top, clear, freeze,
record/resume, previous/next frame, flags, page up/down, Y-axis settings, zoom
in/out, search, and close/back.

## Records and reports

```mermaid
flowchart TD
    PROC["Diagnostic procedure"] --> SAVE["Save results"]
    LIVE["Live Data"] --> REC["Record stream"]
    SAVE --> SORT["Sort/select PDF sections"]
    SORT --> PDFMETA["PDF details"]
    PDFMETA --> OUT["PDF report"]

    PDFMETA --> NAME["File name"]
    PDFMETA --> VEH["Vehicle"]
    PDFMETA --> BRAND["Brand"]
    PDFMETA --> CUSTOMER["Customer"]
    PDFMETA --> OP["Operator"]

    REC --> REVIEW["Data Stream Review List"]
    REVIEW --> PLAYER["Recorded stream player"]
    PROC --> DTCREC["DTC record"]
    PROC --> COMBOREC["Combined record"]
    DTCREC --> DTCVIEW["DTC record viewer"]
    COMBOREC --> COMBOVIEW["Combined record viewer"]
```

## Folder map

```text
Android/
|-- analyze-apk.ps1               Automated extraction/report pipeline
|-- APP_MAP.md                    This visual map
|-- ANALYSIS.md                   Architecture findings
|-- analysis/
|   |-- MAIN_APP-20260619-232725/
|   |   |-- apktool/
|   |   |   |-- AndroidManifest.xml
|   |   |   |-- res/layout/       MAIN_APP page layouts
|   |   |   |-- res/navigation/   Complete named navigation graph
|   |   |   `-- smali/            Bytecode-level fallback
|   |   |-- jadx/
|   |   |   `-- sources/com/imsd/pd5x/
|   |   |       |-- view/fragments/
|   |   |       |-- service/
|   |   |       `-- utils/
|   |   `-- reports/
|   |       |-- service-catalog.csv
|   |       |-- ui-files.csv
|   |       `-- ui-binding-hits.csv
|   `-- DIAG_APP-20260619-233052/
|       |-- apktool/res/layout/    DIAG_APP page layouts
|       |-- jadx/sources/
|       |   |-- com/imsd/diagur5x/diagnosis/
|       |   `-- com/example/hellojnicallback/JniHandler.java
|       |-- reports/
|       `-- external-native-libraries/
|           |-- inventory.csv
|           |-- service-string-hits.csv
|           `-- strings/
|               |-- libVag.txt
|               |-- libBmw.txt
|               `-- ...
`-- .tools/                        Jadx and Apktool
```

## Main control loop

```mermaid
sequenceDiagram
    participant U as User
    participant M as MAIN_APP
    participant D as DIAG_APP UI
    participant J as libDiagJNI
    participant B as Brand library
    participant V as Vehicle interface

    U->>M: Select Diagnostics or Service
    M->>D: Launch with selected package/function
    D->>J: DiagLaunch and request first page
    J->>B: Start manufacturer workflow
    B-->>J: Menu/page blocks
    J-->>D: Title, text, choices, buttons
    D-->>U: Render procedure page
    U->>D: Choose option or enter value
    D->>J: inputResult / lowleveluiresult
    J->>B: Continue selected routine
    B->>V: Diagnostic request when required
    V-->>B: ECU response
    B-->>J: Result or next page
    J-->>D: Updated page/progress/data
    D-->>U: Display status and result
```

The last vehicle-interface step is inferred from the native diagnostic architecture.
Static extraction confirms the UI/JNI/manufacturer-module boundaries, but transport
packets and prerequisites still require controlled protocol analysis and bench tests.
