# Tree browser behavior

This document defines the Android phone browser-tree state and refresh contract.

## Inline filename search (Issue #325)

- The bottom-toolbar Search action opens the focused pane's inline filename search. It uses the case-insensitive match selector and shared filename matcher. New searches default to partial matching; prefix, suffix and exact are selectable without symbols. Legacy wildcard and extension shortcuts are retained in partial mode, including single-character wildcard queries.
- Changing the query or match mode cancels/restarts the search and clears previous result selections; closing and reopening inline search resets to partial matching. Preserve the focused root, existing result actions and normal browser behavior.
- Place the search header (single-line short hint and match selector) above the pane body in normal measured vertical layout, including during startup. Do not overlay it using a fixed estimated height. The first list row, empty state and loading state must remain below the entire header at narrow widths and enlarged font scales. Normal breadcrumb layout is unchanged.
- Regression coverage exercises the actual inline header's default and mode selection and measured bounds relative to pane content at enlarged font scale. Physical-device verification remains required.

- A single in-memory search session is owned by the browser ViewModel, not by the composed pane. Opening a file viewer and returning retains the root, query, match mode, results and result scroll position without restarting the search. Searches in progress continue while the viewer is open. Closing search or starting search in the other pane cancels and discards the old session. File operation removal events also update results while the viewer is open.
- Opening an image, audio or video hit uses the currently available results of the same media category as its playlist; preserve result order and include the clicked entry. Folder hits reveal the location and close search. Normal tree browsing and selection actions remain unchanged.

## Folder expansion scroll anchor (Issue #333)

- Tapping a collapsed folder row in the normal tree must keep that exact row reachable when the accordion policy closes a preceding sibling containing many files. Use the position-unique tree row key, not its old numeric index or a possibly duplicated entry id.
- When the newly expanded row moves toward the beginning of the flattened list, request its new index as the scroll anchor in the same UI update. Wait for the expanded row in the new tree, not the previous snapshot that still includes the closed sibling's children. Align it at the top where possible; do not wait for the directory's file listing to finish.
- Consume the anchor once; normal expansion without an upward index change, manual scrolling after expansion, periodic refresh, search results, and breadcrumb navigation must not trigger an additional jump. A subsequent row click or breadcrumb action supersedes a pending anchor. Keep both panes independent and preserve existing expansion, cache and selection rules.
- Regression coverage exercises a preceding folder with thousands of children, duplicate entry ids with distinct row keys, an unexpanded intermediate snapshot, normal expansion and an absent target. Verify on-device that the opened folder remains visible in local and SMB trees.

## Directory listings

- `PaneController` owns the authoritative child listing for directories that have been opened in the tree.
- Local expanded directories are refreshed from filesystem change notifications.
- Expanded SMB directories are refreshed by the browser's SMB polling policy.
- Operations handled by `OperationEngine` report affected container ids; direct mutation flows such as new-folder/new-text creation refresh their affected directory through `PaneController`.
- Refresh work is scoped to affected directories. A change in one directory must not force an application-wide or whole-tree rescan.

## Entry timestamps (Issue #316)

- Ordinary folder and file rows display their last modification time (`XEntry.mtime`), matching the existing `SortBy.DATE` comparator. Do not substitute a creation timestamp when the modification time is unknown (omit the date instead). Preserve `creationTime` metadata for details and other existing consumers.
- SMB uses the server-provided directory modification time (Rust or SMBJ). Adding, removing or renaming a direct child may change it; changes inside deeper descendants need not change it. Reuse the existing parent listing refresh and sorting; no recursive scans or extra per-folder requests.
- Regression tests verify that differing creation/modification timestamps display the modification time, that an updated modification time changes the date, and that unknown modification time is not replaced by creation time. On-device verification: select modification date descending, add a file directly to a child folder, refresh the parent listing and compare the displayed time and order with the NAS.

## Folder and file counts

Tree rows may show the number of **direct** child folders and files for an ordinary directory. These counts are intentionally non-recursive and are loaded lazily for rows whose child listing is not already available.

The count shown for a directory must describe the same filesystem contents as the latest successful browser refresh for that directory:

1. When `PaneController` successfully re-lists a directory, the resulting child list is also the authoritative source for that row's direct folder/file count. The count cache must be updated from that list and visible rows must observe the update.
2. When a refresh targets a directory with no cached child listing (for example, a collapsed visible folder), its cached direct count must be invalidated and a visible count row must lazily re-read that directory.
3. A failed directory listing must not replace a previously successful count with a fabricated zero value.
4. Updating one directory's count must not invalidate unrelated directory counts.
5. The same rules apply to local and SMB directories. SMB connection-root rows remain excluded from direct child counts because they are connection/routing nodes rather than ordinary directory listings.

This keeps tree counts fresh without adding recursive scans or broad refreshes to normal navigation.

## Video thumbnail information shortcut (Issue #290)

- The regular tree list keeps its existing behavior: tapping a video thumbnail opens its storyboard, tapping the rest of the row opens the file, and long-press opens the entry menu.
- For videos with a **LARGE (80 × 56 dp)** or **EXTRA_LARGE (104 × 72 dp)** thumbnail, show only a **white `Info` glyph** in the thumbnail's **top-left**, with the visible glyph's top-left about **2 dp** inside the thumbnail. Do **not** draw the previous translucent black circular background or a background clip. Keep a transparent **40 × 40 dp** hit target anchored directly to the thumbnail's top-left for accessibility. Its action opens the existing `DialogRequest.Details(entry)` dialog with size, media metadata, and any embedded comment. This must not start playback or open the storyboard.
- The bottom-right remains reserved for duration and the center for the play glyph. The overlay must not change list geometry.
- SMALL (36 × 36 dp) and MEDIUM (56 × 42 dp) lack space for a separate reliable touch target; they retain details via the existing long-press menu. Non-video files and the lightweight startup row do not show this shortcut.
- Both local files and SMB entries use the same callback. Respect read-only/snapshot state and any pending destination-selection workflow, and provide an accessible content description for the action.
- The test contract covers the video/size/snapshot visibility policy and verifies via UI interaction that tapping the info overlay invokes details without invoking the thumbnail storyboard or row open action.

## Compact tree indentation (Issue #292)

- The tree's visible hierarchy guide reserves **8 dp per visible level** rather than 12 dp. The maximum visible indent remains governed by the existing browser setting (0–4 levels). At four levels the guide occupies 32 dp, down from 48 dp.
- Both the lightweight startup rows and normal rows use the **same** indent calculation so thumbnail and filename positions do not jump as the list finishes loading. Deep hierarchy still compresses to the most recent visible levels, without changing the breadcrumb's full path.
- The expand chevron keeps its former **12 dp canvas width** plus its existing leading 1 physical pixel; its ordinary **non-thumbnail** leaf-placeholder width is identical. Thumbnail leaves use the narrower 4 dp slot documented below (Issue #297). Reducing the guide indentation must not shrink the arrow glyph or alter row tap, long-press, selection, or expanded/collapsed behavior.
- Guide elbows, vertical continuation lines, and branch ends remain inside the reduced slots. Thumbnail, selection-control, and row-height dimensions do not change.
- Regression checks cover 0, 1, 2 and 4 visible indent levels and the fixed chevron/placeholder width. Visual verification on an actual device remains a separate completion gate.

## Thumbnail-to-tree gap (Issue #297)

- A video or image **thumbnail leaf row** has no expand chevron; the empty space between the last tree guide and the thumbnail is **4 dp**, rather than reserving the container's full 12 dp chevron width plus its existing lead pixel.
- Keep the **8 dp per visible tree level** guide geometry unchanged, and leave the container chevron at **12 dp**. Folder rows and non-thumbnail file rows keep their existing leading slot; this change targets wasted space in thumbnail rows only.
- The regular row and lightweight startup row must apply the same thumbnail-leaf gap, so swapping between row modes cannot shift the thumbnail horizontally. Existing thumbnail sizes, filenames, details icon, playback and row hit targets are unchanged; Issue #300 retains the selection circle at the row's trailing edge while compacting its width.
- Regression coverage asserts the 4 dp thumbnail-leaf gap remains narrower than the existing 12 dp chevron slot; on-device visual inspection verifies the reduced spacing and retained tree connectors.

## Trailing selection circle with compact padding (Issue #300; correction to #299)

- The selection circle **always stays at the far right end** of a selectable row. For thumbnail leaves the exact order is **tree guide → thumbnail → filename/details → selection circle**. Never place it between the thumbnail and the filename. This supersedes the mistaken placement from Issue #299 / PR #298.
- For thumbnail rows only, the selection slot is **24 dp** wide with a centered **20 dp** circle (**2 dp** horizontal space on each side). Other selectable rows use the original **36 dp** slot with a centered 20 dp circle (8 dp per side).
- Keep the existing 6 dp trailing gap from thumbnail to filename. Keep the 4 dp guide-to-thumbnail space from Issue #297, the thumbnail's playback/storyboard action and top-left white info glyph.
- Regular and lightweight startup rows follow identical layout order and widths, so content stays aligned between render phases. Startup rows still have no selection click handler.
- A selection click must only select, never open or play a file. UI tests check **trailing-edge position**, exact slot size within physical-pixel rounding tolerance, centered circle and nested click isolation. Physical-device confirmation is still required.

## Breadcrumb parent navigation closes child expansions (Issue #305)

- Clicking an **ancestor** in a pane's breadcrumb (e.g. browsing `A/B/C` then selecting `A`) focuses that ancestor and **collapses every previously expanded descendant** below it, so `B` and `C` are closed. The chosen ancestor remains expanded (showing its immediate children) and its ancestor chain remains reachable.
- Keep expansions on unrelated branches unchanged. Use the existing visual-parent map for virtual Apps/archives when available, with `XId.parent` for filesystem/SMB URI ancestry. Apply the same behavior in both panes, including while the startup loading UI is shown.
- Clicking the **currently focused breadcrumb** does not clear its descendants; the existing reveal/scroll behavior remains. Non-breadcrumb `revealPath`, expansion toggles, search results and selection actions are unchanged.
- Update the live tree's expanded set and the persisted session-expanded set together. Do not clear cached child listings, selection, or sort preferences; this is a visibility/expansion change only.
- JVM regression tests cover normal nested paths, unrelated branch retention, same-level taps, virtual visual parents and non-ancestor navigation. CI checks and actual device verification cover local and SMB breadcrumbs in both panes.

## Image preview deletion (Issues #308, #310)

- Show the same outlined Delete (trash) icon used by the browser selection toolbar in the image viewer's bottom operation toolbar (Issue #312), with the existing localized delete accessibility label. Hide the shortcut for entries that are not writable, including read-only archive members.
- Only the settled image can be deleted; disable the action during a page transition. Capture that exact entry before displaying the same confirmation dialog as the file list. Canceling the dialog leaves the image and browser unchanged.
- Submit a single-entry `FileOp.Delete` through the existing operation engine, not a direct filesystem mutation. Keep the preview open and prevent repeat deletion or paging while the operation is running. On success remove the exact deleted entry from the viewer's image list and display its next sibling in the existing order, or the previous sibling when the deleted entry was last. Return to the previous screen only when no images remain. Update the title and page counter, reset zoom and pager state to the replacement image, and exclude deleted entries from swiping and Cast selection. The existing operation-event handling refreshes the affected browser listings and counts. On failure or cancellation retain the preview and re-enable the action; the existing result notification reports errors. Leaving the viewer manually does not cancel the submitted operation.
- Regression coverage checks the delete icon, read-only and disabled states, confirmation target and cancel behavior, plus next/previous selection, consecutive deletion, final-image deletion and a missing target. Verify success/failure, local and SMB deletion, and browser refresh on-device; preserve image swipe, zoom and Cast controls outside deletion.

## Image preview file operation toolbar (Issue #312)

- When viewer chrome is visible, show a bottom floating toolbar with exactly three actions, in order: Delete, Share, Cast. Reuse the browser's Delete and Share button implementations, icons and tooltips, and the existing image Cast route button. Do not show Copy, Move or Compress in the preview; the browser retains its existing five selection actions unchanged. The top bar retains close, filename and page counter; no duplicate Cast or Delete button. Tapping the center of the image hides/shows both bars; left/right taps follow the image navigation contract below.
- Delete and Share target only the settled image, and are disabled while paging or deleting. Recheck the settled entry before dispatch. Read-only entries cannot be deleted (hide Delete as before); Share follows existing external-read eligibility. Share invokes the existing Android share flow without closing the preview.
- Delete retains confirmation and next/previous auto-advance behavior of #308/#310. Cast continues to use the settled image and the existing session lifecycle; moving its route button does not introduce another controller or disconnect the receiver.
- Keep the bar within navigation insets in portrait and landscape. Regression coverage verifies that only the requested preview file actions are shown, browser actions remain unchanged, disabled/read-only behavior and the shared deletion confirmation. Device validation covers the actual Cast button, local/SMB files and auto-advance.


## Search history (Issue #336)

- Completed filename searches are stored on-device in newest-first order. The history keeps at most 20 non-empty queries of at least two characters and removes case-insensitive duplicates when a query is reused.
- The active search header provides an explicit history control. Selecting a saved query updates the current query and retains the selected match mode; search continues through the existing session and result-selection rules.
- Users can clear all saved queries from the history list. History does not change the default partial match mode or the retention of search results while opening a viewer.
- Regression coverage verifies history visibility, newest-first entries, query reuse without changing mode, and clearing. Physical-device confirmation remains required.

## Image viewer gestures and navigation (Issues #342, #335)

- Keep the existing logical image playlist and settled-page selection for all local, content, SMB and search-result entries. At fit scale, split the viewport horizontally into thirds: a confirmed single tap on the left/right third selects the previous/next page, and the middle toggles chrome. Do not wrap at either end. While zoomed, a single tap toggles chrome instead of paging. Double tap takes precedence over a single tap, zooms to 2.5× around the touch position, or resets to fit; pinch remains 1–6× and dragging pans a zoomed image. A pinch must never page. When zoomed, one-finger movement below system touch slop must not be consumed as a pan; preserve tap detection, including small natural finger jitter during both taps of a double tap (#344). Start panning only after cumulative movement exceeds touch slop; once a pan or pinch is recognized, consume it through finger release. At fit scale single-finger swipe remains owned by the pager. A non-settled page and a pending/in-progress delete must not dispatch navigation or chrome changes. Reset transforms when leaving the settled page, and retain swipe navigation at fit scale.
- Keep Delete, Share and Cast in the existing bottom floating operation toolbar, above operation messages. Viewer-only rotation and details belong in the top chrome; rotating is a display-only operation and must not modify the file or Cast bytes. Hide both bars and the thumbnail strip together on a center tap. Maintain the filename and page count, system bar insets and external navigation/back ownership.
- The thumbnail strip (#335) follows the settled page, uses the existing playlist and thumbnail provider, highlights the selected image, and dispatches explicit selection via the same pager, never a separate playlist. Hide for a single image and disable selection during delete. Limit thumbnail decoding to visible items. Keep full-image composition bounded to the current page and at most one neighbor on each side; preserve input-size limits and cancel obsolete reads cooperatively. Show a retry action for failed image loads.
- Regression checks: left/middle/right thresholds, zoomed click behavior, first/last pages, busy/non-settled guards, double-tap precedence, swipe/pinch, rotation and selection reset, deletion auto-advance, thumbnail selection and Cast settled-page synchronization. Actual local/SMB browsing and physical-device gestures remain acceptance gates.
