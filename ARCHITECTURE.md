# Patram editor architecture

The Android editor lives in [com.patram.pdf](app/src/main/java/com/patram/pdf).
MergeActivity coordinates the screen, tool dialogs, lifecycle and user actions.
Keep provider access and document processing outside view callbacks where possible.

## Ownership

| Component | Responsibility |
| --- | --- |
| CompressionPanel and CompressionChoice | Bind the single and batch menus to explicit compression presets. |
| PageComparison | Display the original and processed pages for review. |
| ToolViews and PatramStyle | Share editor controls and spacing. |
| ActivityWorker | Finish queued writes before cleanup. Only interrupt read-only work. |
| Diagnostics | Keep the last task and error category in memory without exception messages or file details. |
| Workspace | Encode and validate checkpoint metadata and private file references. |
| WorkspaceStore | Load and save editor preferences, including filename changes. PrivateStorage reads the same snapshot before cleanup. |
| ExportQueue | Keep the ordered list of unsaved items and the selected save target on the main thread. |
| DocumentAccess | Adapt Android document providers, the system save picker, and open/share intents. |
| ExportFile | Prepare filenames and MIME types, stream output and verify the saved bytes. |
| PdfPreview | Render a bounded bitmap for editor previews. The caller owns the returned bitmap. |
| PdfPrintAdapter | Send the requested pages to Android printing using the supplied executor. |
| ReaderActivity and ReaderSession | Manage the continuous reader and its separate resume checkpoint. |

## Save and recovery

1. A tool writes a private output on the worker. The activity queues the completed file and checkpoints its metadata before launching the picker.
2. The selected item is identified by its private filename. Multiple results can have the same display name. On restore, a missing target leaves the picker without a target so another file cannot be substituted.
3. The activity passes the selected item to the worker. DocumentAccess opens the Android streams and ExportFile verifies the result.
4. On verified success, the activity removes the item, checkpoints the queue, and schedules deletion of the private file. Cancellation, a failed write or unavailable verification leaves the item available for retry.

Preserve existing workspace keys when changing the storage format or supply a migration.
ExportQueueTest covers selection and restoration. ExportFileTest covers provider failures.
Run the local unit suite with the Gradle task :app:testDebugUnitTest. Android picker, printing and sharing flows also need device testing.

## Editor boundaries and compatibility

MergeActivity coordinates the editor lifecycle. ImportController inspects staged files, ExportController owns pending output creation and failure cleanup, and BatchController coordinates pinned inputs and page previews. SignaturePanel owns the drawing UI. EditTool separates typed operations from legacy saved names. DocumentLimits holds shared size budgets. TemporaryFiles validates generated names against the cleanup rules.

The Java deprecation audit identified legacy window insets, system bar flags and colours, soft input resizing, bitmap region decoding and picker result callbacks. ReaderActivity now uses Activity Result launchers for opening and saving. Keep the API 26 fallback paths covered by the compatibility matrix. Changes to the remaining editor picker callbacks require testing cancellation, process death and pending export recovery. Test edge-to-edge dialogs and keyboard visibility before replacing older window flags.
