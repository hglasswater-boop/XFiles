# Android image clipboard

Copy image to clipboard is distinct from copying files to a directory and from sharing via the chooser. The file context menu and image preview toolbar expose a single-image clipboard action for readable local and SMB files supported by the existing external-read providers. Other entries are not eligible.

Use Android ClipboardManager with a content URI and image MIME type, reusing the existing local FileProvider or SMB RemoteFileProvider. The OS handles temporary read grants to clipboard consumers. Do not decode, recompress, stage or expose credentials. The original file must remain readable (including NAS connectivity) when the recipient reads it. Copy failure is reported; Android may display its own clipboard confirmation. The recipient must support pasting images; verify ChatGPT on a physical device rather than assuming compatibility.

The preview action targets the settled page only and is disabled during paging or deletion. Existing delete/share/cast and file-transfer behavior remain unchanged.

Acceptance: local PNG clipboard URI returns original bytes and image MIME; SMB clipboard data uses the remote provider; non-images and unreadable entries are rejected; preview dispatch and disabled state tested; verify local and SMB paste into an image-capable external app on device. Tracking: #321.
