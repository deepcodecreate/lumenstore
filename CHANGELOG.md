# Changelog

All notable changes are documented here. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

## [0.7.7-beta]

### Fixed
- Icons and screenshots of F-Droid apps that failed to load now fall back to the official F-Droid mirrors, IzzyOnDroid images fall back to its alternate host, and images hosted on raw.githubusercontent.com fall back to jsDelivr. This is the same mirror switching the F-Droid app does, so apps that showed an empty icon or no screenshots on networks where f-droid.org or GitHub is slow or blocked now load
- The slide-down menu on the home screen could show an incomplete card after a refresh: the counters or the update button were missing, or rows stayed invisible. The card now updates its counters and actions in place when a scan finishes, without closing the sections you opened, and no row can stay hidden

### Changed
- The Explore hero slider now introduces Terbian, KernelPatch and GhostIde. Pond and Proxy Share were removed from it

## [0.7.5-beta]

### Added
- A new search experience on Explore. Tapping the search bar opens a panel with a circular reveal animation. It shows recent searches and category chips, and as you type it suggests matching apps, categories and earlier searches. Pick a suggestion to open an app or a category, or press search to see all results

### Fixed
- Anti-features no longer show up under the loading screen on detail pages. They load together with the rest of the information and are collapsed by default

## [0.7.4-beta]

### Fixed
- Apps from the F-Droid and IzzyOnDroid indexes no longer disappear from the home screen and their updates are detected again. The new lite index was being read as an old format index, so nothing matched
- If the lite index cannot be loaded for any reason, the full index is used instead of showing nothing

## [0.7.3-beta]

### Added
- A button at the bottom of app detail pages opens all the other apps by the same developer, found by the GitHub owner or the author name across the F-Droid, IzzyOnDroid and Lumen catalogs

### Changed
- Update checks for F-Droid and IzzyOnDroid read a small lite index from the Lumen repository instead of the full index, so they finish in moments and the download after an update is tiny. The full index is only used to build the Explore catalog in the background
- Manual repositories never make you wait for a full re-check again. When a saved result is older than its limit it is shown immediately and refreshed in the background, and the list updates quietly when the refresh finishes. Saved results are also trusted for five minutes before GitHub is asked again, and pulling down on the home screen still re-checks GitHub apps right away
- The live index check no longer downloads the full index while you are on the home screen

## [0.7.2-beta]

### Fixed
- Pulling down on the home screen no longer forces a full rescan of every manual repository. Manual repositories use their saved results again, so update checks finish quickly after the first check
- The live index check runs on its own thread, so a mirror download can no longer make a scan wait in line behind it

### Changed
- Index matching is remembered while the index file and your installed apps stay the same, so repeated scans skip parsing the big indexes and finish much faster

## [0.7.1-beta]

### Changed
- F-Droid and IzzyOnDroid are now read from compact live mirrors kept in the Lumen repository instead of downloading their full index files. The mirrors are rebuilt every ten minutes by an action that compares each source with the previous copy, so added, removed and updated apps appear without delay. When a mirror is not available the official F-Droid and IzzyOnDroid indexes are used as before
- While the home screen is open, the mirrors are checked about every 45 seconds with a tiny conditional request. When an app gets an update the list refreshes quietly and the update shows up right away
- Pulling down to refresh the home screen now only forces a re-check of GitHub apps and their releases. Apps from the F-Droid, IzzyOnDroid and Lumen indexes stay live on their own

## [0.7.0-beta]

### Added
- App detail pages now show a rounded download count. GitHub and Lumen apps use the real download counters of their release APK files, and IzzyOnDroid apps use IzzyOnDroid's public yearly download statistics. The number is rounded to one significant figure, so 115 shows as 100 and 151 as 200. F-Droid publishes no usable per-app counts, so nothing is shown when no other source has them

### Changed
- Detail pages stay on a loading screen until their data has arrived, then the sections appear together with an animation, so the layout no longer jumps while information loads
- The security scan loading screen no longer draws the radar sweep and the ring around the percentage. The score ring now appears when the scan finishes

## [0.6.9-beta]

### Changed
- Explore opens instantly from the saved catalog even when it is older than six hours. It refreshes quietly in the background and the new catalog is used the next time, instead of making you wait for a full download
- F-Droid and IzzyOnDroid indexes are downloaded as the compressed index-v1.jar archive, which is several times smaller than the plain JSON, with the plain file as a fallback. A mirror that times out no longer stops the other mirrors from being tried
- The Lumen index is served from the saved copy immediately and refreshed in the background. When there is no saved copy, GitHub and the jsDelivr mirror are queried at the same time and the first answer wins
- The security scan screen has a new loading state: a live progress ring with a glowing head and a radar sweep, a step by step checklist, and the results appear with an animation when the scan finishes. The empty cards no longer show while scanning

## [0.6.8-beta]

### Changed
- The security shield no longer marks apps as risky because of their permissions or manifest settings. An app is now listed only when a malware database or the stalkerware list actually identifies it
- Apps are checked against Team Cymru's free Malware Hash Registry, which combines the results of more than 30 antivirus engines. No account or key is needed, and only file hashes are sent, over WHOIS with a DNS fallback
- Package names and signing certificates are compared with Echap's public stalkerware indicators list, downloaded from GitHub and cached for a day
- Removed the optional VirusTotal key and the permission based app analysis
- The live network list keeps its order while it updates. Rows change in place, new apps are added at the bottom, and the list sorts by today's usage only when you open the tab. The Today and Live speed switch was removed

## [0.6.7-beta]

### Added
- A security shield screen, opened from a new shield button in the home toolbar. It gives the device a 0 to 100 security score and checks the security patch level, Android version, screen lock, debugging, root signs, accessibility services, device administrators, notification access, app verification and private DNS
- Installed apps are analyzed on the device for risky permissions, debuggable builds, outdated target versions, apps open to other apps without a permission, debug or weak signing certificates, unknown install sources and long-unmaintained apps. Each risky app shows its reasons and has shortcuts to app info and uninstall
- The shield compares your patch level with CISA's public list of exploited Android vulnerabilities
- Optional VirusTotal reputation checks for the riskiest apps. Add your own free API key and only file hashes are sent, with results cached for a week
- A live network monitor in the same screen shows the device's download and upload speed and how much data each app has used today. Per-app usage needs the usage access permission

## [0.6.6-beta]

### Added
- Anti-features from the Lumen repository are shown on an app's page. They are read from the app's own metadata as well as from its versions, with the repository's titles and per-app reasons when the index provides them

### Changed
- The Lumen index is read live from GitHub into memory instead of being downloaded as a file, with a short in-memory cache, ETag revalidation and a jsDelivr fallback. New apps and changes appear without waiting for the explore cache
- Update checks read F-Droid, IzzyOnDroid and Lumen at the same time, and large indexes are not re-checked on the network again within 15 minutes unless you force a refresh
- The release rules screen is simpler: a channel selector with a short explanation, advanced options that stay folded until needed, and compact release cards that expand on tap
- The removal message for manual repositories and the release rules messages follow the app theme

### Fixed
- The three-dot menu in the manual repositories list opens upward near the bottom of the screen and shows every option, or scrolls when the screen is too short
- Snackbar messages now use the app colors and their text is visible
- Buttons on the GitHub profile screen stay on one line instead of wrapping
- Buttons in the release rules screen have clear spacing between them

## [0.6.4-beta]

### Fixed
- Installed apps are no longer pinned to the home screen as Lumen Store shortcuts carrying a Lumen badge under the icon
- Installs now go through the system installer exactly as other app stores do: the app name and icon are registered with the install session and the install is marked as started by the user, so the launcher adds the real app icon to the home screen by itself when its Add icon to Home screen setting is on

### Removed
- The pin shortcut request that appeared after a first install

## [0.6.3-beta]

### Added
- Manual repository management: a new Manage releases screen lists every release tag and APK asset of a GitHub repository
- Per repository you can choose the release channel (auto, stable, pre-release, all), limit updates to tags containing a word such as rc or a regular expression, set the version updates are checked from, pick the preferred APK by name with wildcards, and tell the app which tag your installed version is
- A repository can be linked to a specific installed app when its package could not be detected

### Fixed
- Installed apps whose package differs from the repository only by a suffix such as debug, beta, nightly or foss are now recognised and shown as installed instead of missing
- Pre-release update memory no longer overrides a release channel chosen by the user
- File names such as v0.6.2 or beta.apk are no longer mistaken for an app package, which left installed apps unrecognised
- When a repository declares several packages and none is installed, the same package is now chosen on every scan instead of a random one
- The release page fallback now picks the APK that matches the device architecture instead of the first file listed
- Removing a repository now also removes its apps when the saved link differs only by case, a trailing slash, www or .git
- Repositories without a detected package are re-checked every six hours instead of every day

## [0.6.2-beta]

### Changed
- Several downloaded apps are now installed one after another: the next install dialog appears only after the previous install finishes, is cancelled or fails
- App detail buttons now show Installing... or Updating... for the whole install and no longer flash back to Install or Update while the system is still installing
- After an install completes the detail page switches straight to the Open and Uninstall buttons
- Cancelled installs are detected from the system install session instead of guessing, and tapping install again while the confirmation is pending reopens it

## [0.6.1-beta]

### Changed
- Loading placeholders in app lists now share a single animation clock and cached theme colors, which removes per-item animators and theme lookups while scrolling
- Smoother list binding: each row now updates its text once instead of twice

## [0.6.0-beta]

### Changed
- New version comparison engine: pre-release steps such as v5.0 rc0 to v5.0rc1 are detected, numbers are compared safely, and words like src or device are no longer mistaken for pre-release markers
- GitHub releases are now chosen by the highest compatible version instead of listing order, so backport releases and overlapping tags no longer hide the real latest version
- Auto-matched GitHub apps now follow the same stable or pre-release track as the installed version
- The installed release tag is now recorded from the download link, so updates are detected even when the APK name has no version and the version name does not change
- GitHub releases referenced by indexes are resolved in parallel for much faster list and update refreshes

## [0.5.10-beta]

### Changed
- The Explore Lumen apps slider changes slides sooner and moves with a single smooth, cleaner animation; transitions, page dots and the progress fill share one timing
- Each anti-feature in the app detail now shows a short description in the app language

## [0.5.9-beta]

### Fixed
- The Explore Lumen apps slider now advances automatically on right-to-left layouts too
- Swiping the slider by hand no longer squeezes the banner into a clipped square shape; the transition is now flat and clean

### Changed
- Each anti-feature in the app detail now shows a short description in both Persian and English

## [0.5.8-beta]

### Fixed
- The Home add-button menu no longer cuts the top item while opening and no longer mixes up when the list is scrolled quickly
- The add button could stay hidden after quick direction changes while scrolling; it now always follows the last scroll direction

### Changed
- The Lumen apps slider in Explore is slower, with longer transitions, animated page dots and a progress fill on the active dot
- Anti-features in the app detail now show an icon matching each one
- Releases, including beta versions, are published as the latest release

## [0.5.7-beta]

### Fixed
- An update now stays in the Home update list until the install is really confirmed and the installed version is compared with the latest version
- The three-dot menu has four equal sharper corners and its pointer arrow sits exactly under the button

### Added
- Downloads: long-press an installed item with a kept APK to delete only its APK (the item stays in the list) or extract the APK into a chosen folder
- The Explore Lumen apps slider now plays automatically with strongly animated transitions and returns to the first slide after the last one

## [0.5.6-beta]

### Changed
- Explore hero is now a slider that introduces Lumen's own apps (Terbian, Pond and Proxy Share) with their icons and background colors taken from each icon
- The three-dot menu now has equal, larger corners on all four sides and the pointer arrow moved so it no longer breaks the shape
- Pull-to-refresh indicator now floats above the content instead of pushing it down

## [0.5.5]

### Changed
- All pull-to-refresh views now use the Material 3 Expressive loading indicator in a round container, and the content slides down while you pull
- Releases are published as stable and marked as latest instead of pre-release

## [0.5.4] - Beta

### Fixed
- Updates are no longer taken from debug APKs: debug builds are ignored when a release APK exists
- `com.rk.xededitor` is removed from every list, including Home, Explore, search and repository indexes

### Changed
- The profile README on the GitHub account page now sits right under the account header, above the repositories

## [0.5.2] - Beta

### Changed
- GitHub account page redesigned to be minimal and compact: smaller avatar and header without the oversized card, one slim stats row, a single-row action bar, tighter repository, language, people and activity items

## [0.5.1] - Beta

### Fixed
- Lumen Store is now detected in the Home list so its own updates appear
- Manual repositories showing "None found" during a scan: the saved list is recovered automatically

### Changed
- R8 shrinking turned off again until fully tested on devices
- Releases now include both release and debug APKs with checksums

## [0.5.0] - Beta

### Added
- Scan installed apps and match them against F-Droid, IzzyOnDroid and GitHub releases
- One-tap install and update with ABI-aware APK selection
- GitHub explorer with README rendering, screenshots and profiles
- Custom repositories from GitHub, GitLab and Codeberg
- Google Play search
- Backup and restore, with optional automatic backups
- Material 3 themes, seed colors, icon shapes and live backgrounds
- English and Persian with RTL support
- `lumenstore://app/<package-name>` deep links
- GitHub Actions for builds, releases, CodeQL and dependency tracking

### Security
- GitHub token is encrypted with a hardware-backed Android Keystore key and migrated from plain storage
- System backups are disabled so the token never leaves the device
- File sharing paths restricted to app-private and app download folders
