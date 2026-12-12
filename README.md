# ZapFile

A free, ad-free, private file converter for Android. Kotlin + Jetpack Compose + Material 3.

## Run it (Android Studio)

1. **File → Open…**, pick this `ZapFile` folder, click **Open**. Choose **Trust Project** if asked.
2. Wait for the progress bar at the bottom ("Gradle sync") to finish. The first time takes a few minutes because it downloads libraries.
3. At the top, pick a device (your emulator, or your phone plugged in by USB), then press the green **▶ Run** button.

## What's where

| Path | What it is |
| --- | --- |
| `gradle/libs.versions.toml` | Every library version, in one place |
| `app/build.gradle.kts` | App settings: id, Android versions, libraries |
| `app/src/main/AndroidManifest.xml` | What Android needs to know about the app |
| `app/src/main/res/values/strings.xml` | Every word the user sees (for translation later) |
| `core/` | The brains: formats, the conversion matrix, plugins, search, file-type detection, options and file names, with unit tests |
| `app/src/main/java/app/zapfile/` | All the Android Kotlin code |
| `  MainActivity.kt` | The app's front door; applies the theme and receives shared files |
| `  ZapFileApp.kt` | Bottom bar and screen switching |
| `  ZapFileApplication.kt` | Creates the shared objects (matrix, engines, History…) once |
| `  convert/` | The engines that really change files, the background worker, saving and notifications |
| `  history/` | Remembers the last 100 conversions in a small file on the phone |
| `  feature/home/` | Home: search, Popular, Categories, Recent |
| `  feature/tools/` | All Tools and the per-category screen |
| `  feature/tool/` | One tool: pick files, check them, options, start |
| `  feature/job/` | Progress with Cancel, then the result (Open, Share, Save as) |
| `  feature/openwith/` | "What do you want to do?" after sharing a file into the app |
| `  feature/history/`, `feature/settings/` | History and Settings tabs |
| `  settings/` | Saves your theme choice and recent searches on the phone |
| `  ui/` | Colours, icons, reusable pieces, and open/share helpers |

## Phase status

- [x] 1a: project setup and UI shell
- [x] 1b: conversion matrix and smart search
- [x] 1c: first real conversions
- [x] 1d: video to MP3, PDF to Word, Word to PDF
- [x] 2: more picture, sound, video and archive formats
- [x] 3: PDF page tools, PDF to pictures and text, Enlarge Picture
- [x] AI Enlarge and drag pages
- [x] 4: popular conversions (GIF, Excel/CSV, text, web pages, EPUB, SVG, PowerPoint, PDF to Excel)

## Phase 4: popular conversions

Still all on the phone: no internet permission and no new permissions. One new library: **AndroidSVG 1.4** (Apache 2.0, by Paul LeBeau) for SVG pictures. Everything else is our own code in `:core` (with tests) or Android's own tools.

| Tool | How it works | Honest limits |
| --- | --- | --- |
| **Video to GIF** | Pick the part of the video with two handles (up to 30 s; 5 s by default), smoothness 10/15/20 frames per second, width 320/480/640, loop, and optional dithering. Frames come from Android's video frame reader. The GIF is made by our own encoder (`core/gif`), which picks the best 256 colours per frame (median cut) and can dither (Floyd–Steinberg). | GIFs have no sound and get big; the screen shows an estimated size. Taking exact frames is slow-ish on long clips. |
| **GIF to MP4** | Our own GIF reader (handles frame timing, transparency and disposal) and the phone's H.264 video encoder. The timing of every frame is kept. | No sound (GIFs have none). See-through parts become white. |
| **CSV to Excel**, **Excel to CSV** | Our own Excel reader and writer (`core/sheet`): shared and inline text, numbers, dates, true/false, several sheets; formulas give their saved results. CSV: comma, semicolon or tab found by itself, quotes, line breaks inside quotes, UTF-8 with a byte order mark so Excel shows accents. | Excel to CSV saves one sheet (you pick it); formatting, charts and pictures are not kept. |
| **Excel / CSV to PDF** | A clean table on A4: column widths from the content, long cells wrap, the first row repeats on every page, page numbers. "Fit to width" turns the page and shrinks the letters when needed; "Portrait"/"Landscape" keep normal letters and put extra columns on extra pages. | Colours, merged cells, charts and pictures are not kept. |
| **PDF to Excel** | Words are put into rows by their height on the page and into columns by their left edges (`core/pdftext/TableBuilder.kt`). One sheet per page, or all on one sheet. Numbers become real numbers. | Simple tables only; scanned PDFs have no text (honest message). |
| **Text to PDF** | Android's own text layout, so Hindi, Tamil and every other script work. Letter size 10–16 pt, margins. | Plain text has no bold or colours. |
| **Web page (HTML) to PDF**, **EPUB to PDF** | Drawn by the phone's WebView on A4 pages, **with JavaScript off and every request outside the job's own folder blocked**, then saved through Android's print engine. EPUB: chapters in reading order (container.xml, then the package file's spine), with their pictures and styles; chapters are joined into one PDF. | Pictures and styles stored online are left out. EPUBs with DRM copy protection are refused kindly. |
| **SVG to PNG / JPG** | AndroidSVG draws the picture sharp at 512, 1024, 2048 or 4096 pixels wide. PNG keeps see-through parts; JPG gets a white background. | Rare SVG effects (filters, animation, outside fonts) may be left out. |
| **PowerPoint to PDF** | Our own simple reader (`core/pptx`): slide size and order, text boxes (size, bold, italic, underline, colour, alignment, bullets), pictures, filled shapes, simple tables, background colours and pictures, and what the layout and master add. One PDF page per slide. | Themes, charts, SmartArt, animations, gradients and special fonts won't be exact. |

Old Office files (.doc, .xls, .ppt from before 2007) get a kind message saying how to save them in the new format.

New search words: "gif maker", "xls to pdf", "excel", "ppt to pdf", "slides", "ebook to pdf", "svg to png", "web page", "text to pdf".

Sample files for trying it out are in **Download**: `sample-video.mp4`, `sample-sheet.xlsx`, `sample-data.csv`, `sample-book.epub`, `sample-logo.svg`, `sample-slides.pptx`, `sample-page.html`, `sample-notes.txt`.

### How to test Phase 4 on your phone
1. Open `sample-video.mp4` › **Video to GIF**. Drag the handles to choose 3 seconds › Convert › open the GIF. Then open that GIF › **GIF to MP4**.
2. Open `sample-sheet.xlsx` › **Excel to PDF** (two sheets, table on each). Try **Excel to CSV** and pick the "Summary" sheet.
3. Open `sample-data.csv` › **CSV to Excel** › open it in Excel or Google Sheets.
4. Open a PDF with a table › **PDF to Excel**.
5. Open `sample-notes.txt` › **Text to PDF** (Hindi and Tamil lines). Open `sample-page.html` › **Web page to PDF**. Open `sample-book.epub` › **EPUB to PDF**.
6. Open `sample-logo.svg` › **SVG to PNG** at 2048 px.
7. Open `sample-slides.pptx` › **PowerPoint to PDF**.

## AI Enlarge and drag pages

**AI Enlarge** (in Enlarge Picture, "AI (sharper)", the default):
- Model: **Real-ESRGAN "general x4v3"** (SRVGGNetCompact), © 2021 Xintao Wang, **BSD 3-Clause**. The phone-ready file `app/src/main/assets/models/real_esrgan_general_x4v3.tflite` (4.9 MB, float, SHA-256 `6dfd1145…5517104`) is the Qualcomm AI Hub export, release 0.66.0, whose model card states the BSD-3-Clause licence of the original. The full licence text is in the app under Settings › Open source licences (`assets/open_source_licenses.txt`).
- Runtime: **LiteRT 2.2.0** (`com.google.ai.edge.litert:litert`, Apache 2.0). It tries the graphics chip first and falls back to the main processor. 2.2.0 is used because newer LiteRT needs a newer Kotlin than this project. All its native libraries are 16 KB page aligned (checked with `zipalign -c -P 16`), as Google Play requires.
- Works offline and in private. The model is inside the app, nothing is downloaded, and there's still no internet permission.
- How it works: the picture is cut into 128 × 128 squares that overlap by 16 pixels on each side. Each square is enlarged 4× and only its middle is kept, so the squares fit together without seams (`core/image/AiTiles.kt`, with tests). For 2× and 3×, each 4× square is shrunk by exact area averaging (`AreaResample`). See-through parts are enlarged with the fast Lanczos enlarger. Progress is real and Cancel works between squares. The same size limits as Fast apply.
- Before starting, the screen estimates the time from the speed measured on this phone. Big pictures get a note.
- Tested on a Galaxy A73 (Snapdragon 778G): it runs on the graphics chip at about 95 ms per square. A 480 × 320 photo at 4× took 5 s, a 1200 × 1200 logo at 2× took 16 s, and a 1600 × 1067 photo at 2× took 23 s. Cancel stops part-way and nothing is saved.
- Honest note: the AI adds believable detail, but it can invent small details and may smooth textures. Faces and text may look slightly different. "Fast" is still there.
- Only `arm64-v8a` and `armeabi-v7a` are included, so the app no longer installs on x86 emulators. The APK grew from 33.5 MB to 54.2 MB (AI runtime for two chip types about 15 MB, model 4.9 MB). On Google Play an App Bundle gives each phone only its own chip type, so the AI adds about 14 MB there.

**Drag to move pages** in Organize Pages: press and hold a page, then drag it to a new place. The grid scrolls by itself near the edges and the phone gives a small vibration. It uses **Reorderable 3.1.0** by Calvin Liang (Apache 2.0). The move buttons are still there for anyone who prefers them.

### How to test
1. Open a photo › **Enlarge Picture** › "AI (sharper)" › 2× › Enlarge. Compare it with "Fast".
2. Open a PDF › **Organize Pages** › Arrange pages › press and hold a page and drag it › Done › Save new PDF › check the order.

## Phase 3: what's included

Still all on the phone: no internet permission, no new permissions and **no new libraries**. Everything uses PdfBox-Android (already in the app), Android's own PDF page renderer, and new pure-Kotlin code in `:core`.

| Tool | What it does |
| --- | --- |
| **Split PDF** | One PDF per page, every 2/3/4/5/10 pages, or by typed ranges like `1-3, 5, 8-10` (each part between commas becomes one PDF; `8-` means page 8 to the end, `last` means the last page). The parts come out as **one ZIP** or **into a folder you choose**. |
| **Extract Pages** / **Delete Pages** | Type the pages to keep or to remove. You can't delete every page. |
| **Rotate PDF Pages** | 90° right, 90° left or 180°, for all pages or only the pages you type. |
| **Organize Pages** | Page previews (drawn only when they scroll into view, so big PDFs stay light). Tap pages to select them, then move them (to the start, earlier, later, to the end), turn them, or remove them. "Start over" resets. |
| **PDF to JPG / PDF to PNG** | One picture per page: Screen (96 dpi), Good (150) or Print (300). All pages or only some. Several pages come out as a ZIP or into a folder; a single page gives one picture. |
| **PDF to Text** | The words as a plain `.txt` file, one paragraph per line. Scanned PDFs (pictures only) give an honest "no text inside" message; there is no text recognition. |
| **Enlarge Picture** | 2×, 3× or 4× with Lanczos ("Crisper") or bicubic ("Smoother") resampling and optional gentle sharpening. Works row by row, so memory stays low. Results are limited to about 36 megapixels and 12,000 pixels per side; bigger choices are switched off with a note. It makes pictures bigger and a little crisper but **can't invent detail** like AI upscalers. |

Typed page lists are checked as you type, with friendly messages ("Page 9 doesn't exist: this PDF has 6 pages"). The page tools keep text selectable, because they move the PDF's own pages instead of turning them into pictures.

New search words: "cut pdf", "separate pages", "split", "reorder", "remove pages", "pdf to jpg", "pdf to text", "bigger", "enlarge", "upscale".

### How to test Phase 3 on your phone

1. Open any PDF with ZapFile (several pages work best).
2. **Split PDF** › "By ranges" › type `1-2, 5-` › Split › open the ZIP: two PDFs. Type a page that doesn't exist to see the friendly message.
3. **Delete Pages** › type `2-3` › the new PDF is two pages shorter. Type `1-last` to see that deleting everything is refused.
4. **Organize Pages** › Arrange pages › select a page and tap "Move to the start", turn one, remove one › Done › Save new PDF.
5. **PDF to JPG** › "Print" › Convert › a ZIP with one sharp picture per page. Try "Only some" with one page number to get a single picture.
6. **PDF to Text** › Convert › open the `.txt` file.
7. Open a photo › **Enlarge Picture** › 2× › Enlarge. On a big photo (for example 3000 × 2000) 3× and 4× are switched off with a note.

## Phase 2: what's included

Still all on the phone, no internet permission. New libraries: androidx.heifwriter (Apache 2.0), Media3 Transformer/Effect/Common 1.8.0 (Apache 2.0), Apache Commons Compress 1.27.1 (Apache 2.0) and XZ for Java 1.10 (public domain/0BSD). No FFmpeg and nothing GPL.

**A tool only appears when your phone can really do it.** The app asks Android what the phone's chips support (for example, HEIC output needs an HEVC encoder, AVIF needs Android 12 and an AV1 decoder, Opus needs Android 10).

| Area | What's new |
| --- | --- |
| Pictures | Opens JPG, PNG, HEIC, **WebP, BMP, GIF** (first picture of an animation) and **AVIF** (Android 12+). Saves as JPG, PNG, **WebP** (smaller or perfect), **BMP** and **HEIC** (Android 10+ with the right chip). New **Rotate or Flip Image**. |
| PDF to Word | Now keeps **pictures**, placed between the right paragraphs. New choice **"Keep exact look"**: every page becomes a picture, so it looks exactly like the PDF (but the words can't be edited). |
| Sound | Opens MP3, **M4A, WAV, FLAC, OGG, Opus, AMR, AAC**, and the sound of any video. Saves as **MP3, M4A, WAV, FLAC** and **Opus** (Android 10+). Quality choice for MP3, M4A and Opus. |
| Video | Any video (MOV, MKV, WebM, 3GP, AVI) **to MP4**. **Compress Video** (size 480p/720p/1080p/same and quality). **Mute Video**. Making WebM videos is not offered. |
| Archives | **Create ZIP, TAR.GZ or TAR** from any files. **Extract Archive** unpacks ZIP, 7Z, TAR, TAR.GZ and GZ into a folder you choose. Unsafe archives (names that try to escape the folder, or "zip bombs" that would unpack to huge sizes) are stopped. RAR and password-protected archives can't be opened (no free, permissive RAR library exists). |

### How to test Phase 2 on your phone

1. **Pictures**: open any photo with ZapFile (or use the samples in Download: `sample-picture.bmp`, `sample-picture.gif`) › try *JPG to WebP* (both "Smaller" and "Perfect"), *BMP to PNG*, *GIF to JPG*, *JPG to HEIC* and *Rotate or Flip Image*.
2. **PDF to Word with pictures**: *Word to PDF* on `sample-letter.docx`, then *PDF to Word* on that PDF. The picture is in the Word file. Try again with **Keep exact look**.
3. **Sound**: `sample-sound.wav` › *WAV to MP3*, *WAV to M4A*, *WAV to FLAC*, *WAV to Opus*. Then turn the FLAC or Opus back into WAV. `sample-video.mp4` › *MP4 to M4A* or *MP4 to WAV*.
4. **Video**: any video › *Compress Video* (try 480p, Small) › compare sizes. *Mute Video* removes the sound. A MOV, MKV or WebM › *… to MP4*. Tap **Cancel** while it works: nothing is saved.
5. **Archives**: pick a few files › *Create ZIP* (or *Create TAR.GZ*). Then *Extract Archive* on a ZIP › choose a folder (for example a new folder inside Download) › the files appear in a new folder named after the archive.

## Phase 1c: what's included

Everything happens on the phone. The app has **no internet permission**, no ads and no tracking.

| Tool | What it does |
| --- | --- |
| JPG to PNG, PNG to JPG | Changes the picture format. See-through parts become white in a JPG. You can pick the JPG quality. |
| HEIC to JPG, HEIC to PNG | Opens iPhone photos (needs Android 9 or newer). |
| Compress Image | Light, Medium or Strong. Keeps JPG as JPG and PNG as PNG; HEIC becomes JPG. |
| Resize Image | By longest side (800 to 3840 px) or by percent. The picture keeps its shape. |
| Image to PDF (and JPG/PNG/HEIC to PDF) | One picture per page, in the order you choose. A4 or fit to picture, orientation, margin. |
| Compress PDF | Light and Medium shrink the pictures inside, and text stays selectable. Strongest turns pages into pictures (smallest, but text can no longer be selected). |
| Merge PDF | Joins 2 or more PDFs, in the order you choose. |

Also new:

- **Choose a file** uses the phone's own file picker. No storage permission is needed.
- **The app checks what a file really is** from its first bytes, so a PNG renamed to `.jpg` is still treated as a PNG. If a file doesn't fit a tool, the app says so kindly and lists the tools that can use it.
- **Share or "Open with"** from another app (photos and PDFs) opens a "What do you want to do?" screen.
- **Conversions run in the background** with a progress notification and a Cancel button, so you can leave the screen. Half-finished files are always cleaned up.
- **Results are saved** in **Downloads › ZapFile** (Android 10 and newer). On Android 8 and 9 they are kept inside the app; use **Save as** to put a copy anywhere. Names never overwrite: a second copy becomes `name (1).pdf`.
- **The result screen** shows the size before and after, with Open, Share, Save as and Convert another.
- **History** lists every conversion, successful or not. Tap to open; use ⋮ to share or remove one; **Clear all** empties the list (your files stay).
- PDF to Word, Word to PDF and Video to MP3 show "Coming in the next update".

## How to test each tool on your phone

Sample files are in your phone's **Download** folder: `sample-photo.jpg` (a 3000×2000 photo), `sample-logo.png` (with a see-through background), `sample-document.pdf` (2 pages of text) and `sample-extra.pdf` (1 page). Your own photos and PDFs work too.

1. **JPG to PNG**: Home › *JPG to PNG* › **Choose a file** › pick `sample-photo.jpg` › **Convert**. Expect a bigger PNG (PNG keeps every pixel). Tap **Open** to see it.
2. **PNG to JPG**: pick `sample-logo.png`, set the quality slider, **Convert**. Open it: the background is now white.
3. **HEIC to JPG**: if your camera saves HEIC photos (Camera › Settings › *High efficiency pictures*), take one and convert it.
4. **Compress Image**: pick `sample-photo.jpg`, choose **Strong**, **Compress**. Expect about 85% smaller.
5. **Resize Image**: pick `sample-photo.jpg`, tap **1080 px**, **Resize**. The result is 1080×720.
6. **Image to PDF**: **Choose files**, pick the photo, then **Add more** and pick the logo. Use the ▲▼ arrows to change the order. Try *Fit to picture* or *Landscape*, then **Convert**.
7. **Compress PDF**: pick the PDF you made in step 6. **Medium** shrinks it a lot and text stays selectable. Try **Strongest** too and read the warning. A text-only PDF like `sample-document.pdf` is already tiny, so the app keeps it as it is and tells you.
8. **Merge PDF**: pick `sample-document.pdf`, **Add more** › `sample-extra.pdf`, **Merge**. Open it: 3 pages.
9. **Wrong file type**: in *JPG to PNG*, pick a PNG that was renamed to `.jpg`. The app explains the problem and offers *PNG to JPG* instead.
10. **Share into the app**: in Gallery or My Files, select a photo or PDF › **Share** › **ZapFile**. Pick a tool from the list.
11. **Cancel**: start Compress PDF on a big PDF and tap **Cancel** (on screen or in the notification). Nothing is saved.
12. **History**: open the History tab. Tap a line to open the file; use ⋮ to share or remove it.

## Phase 1d: what's included

Still everything on the phone, still no internet permission.

| Tool | What it does | Honest limits |
| --- | --- | --- |
| Video to MP3 (MP4, MOV, MKV, WebM, 3GP, AVI) | Takes the sound out of a video and saves it as MP3. Choose 128, 192 (default) or 320 kbps. Surround sound is mixed down to stereo. | Only sound the phone itself can play can be converted. Encoding takes roughly 1 second per 10 seconds of sound. |
| Word to PDF | Reads the .docx and draws it on A4 (or the document's own page size and margins). Keeps headings, bold/italic/underline, sizes, colours, alignment, bullets and numbers, simple tables, pictures and page breaks. Any language the phone can show works (Hindi, Tamil...), and the text in the PDF stays selectable. | Columns, text boxes, headers and footers, footnotes, charts and special fonts are not drawn the same as in Word. Old .doc files are not supported yet (the app says so). |
| PDF to Word | Takes the text out of the PDF and rebuilds paragraphs, headings (from bigger or bold text), lists and page breaks in an editable .docx. | Pictures, tables (become lines of text), columns and exact layout are not kept. Scanned PDFs have no text, so the app says so (and suggests "Keep exact look") instead of making an empty file. Reading text from scans (OCR) and opening password-protected PDFs are not planned. Hindi/Tamil text from PDFs can lose some letters, because many PDFs do not store those letters in a readable way. |

New code: `core/docx/` (Word reader and writer), `core/pdftext/` (rebuilds paragraphs from PDF lines), and `convert/AudioEngine.kt`, `Mp3Encoder.kt`, `OfficeEngine.kt`, `DocxPdfRenderer.kt` in the app. MP3 encoding uses **jump3r** (a pure-Java port of LAME, LGPL 2.1+), so there is no native code.

### How to test Phase 1d on your phone

Two new samples are in your phone's **Download** folder: `sample-video.mp4` (60 seconds with a little tune) and `sample-letter.docx` (a letter with headings, lists, a table, a picture, Hindi and Tamil, and 2 pages).

1. **Video to MP3**: Home › search "video to mp3" › *MP4 to MP3* (or *Video to MP3*) › pick `sample-video.mp4` › choose a quality › **Convert**. Tap **Open** to listen: about 60 seconds of notes. Try one of your own videos too.
2. **Cancel**: start Video to MP3 again and tap **Cancel** while it works. Nothing is saved.
3. **Word to PDF**: *Word to PDF* › pick `sample-letter.docx` › read the quality note › **Convert** › **Open**. Check the headings, lists, table, picture, the Hindi and Tamil lines, and that page 2 starts on a new page. Try long-pressing text in the PDF viewer: it can be selected.
4. **PDF to Word**: *PDF to Word* › pick the PDF you just made (or any PDF with real text) › **Convert**. Open it in a Word app: the text, headings and lists are there and can be edited.
5. **Scanned PDF**: PDF to Word on a PDF made of photos (for example one made with *Image to PDF*) explains that it is a scan.
6. **Old .doc file**: Word to PDF on a .doc file says it is the old format and how to fix it.

## Running the checks on a computer

`gradlew.bat :core:test` runs the unit tests for the matrix, search, file-type detection, options, page layout, file names, the Word reader/writer and PDF paragraph rebuilding (Android Studio's own Java works: set `JAVA_HOME` to `C:\Program Files\Android\Android Studio\jbr`).
