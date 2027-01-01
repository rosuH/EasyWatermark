<p align="center">
  <img src="static/app-icon.png" alt="Easy Watermark" width="96" height="96">
</p>

<h1 align="center">Easy Watermark</h1>

<p align="center">
  <strong>No network. That's safer.</strong>
</p>

<p align="center">
  <a href="./README.md">English</a> · <a href="./README_zh-CN.md">简体中文</a>
</p>

<p align="center">
  <img alt="Latest release" src="https://img.shields.io/github/v/release/rosuh/easywatermark">
  &nbsp;
  <a href="LICENSE"><img alt="License MITNC-1.0" src="https://img.shields.io/badge/License-MITNC--1.0-red.svg"></a>
  &nbsp;
  <a href="https://hosted.weblate.org/engage/easywatermark/en/">
    <img src="https://hosted.weblate.org/widgets/easywatermark/en/svg-badge.svg" alt="Translation status">
  </a>
</p>

<p align="center">
  Securely, easily watermark sensitive photos.<br>
  For ID uploads, proofs, and images that should not be reused.
</p>

<p align="center">
  <a href="https://apps.apple.com/app/id6806811093?ppid=63758788-fefa-48c2-90c4-945f1db35855"><img src="static/app-store-badge.png" alt="Download on the App Store" height="64"></a>
  <a href="https://play.google.com/store/apps/details?id=me.rosuh.easywatermark"><img src="static/google-play-badge.png" alt="Get it on Google Play" height="64"></a>
  <a href="https://github.com/rosuH/EasyWatermark/releases"><img src="static/github-release-badge.png" alt="Get it on GitHub" height="64"></a>
</p>

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/featureGraphic.png" alt="Easy Watermark — no network, that's safer" width="880">
</p>

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.jpg" alt="Ship the work, keep the credit" width="22%"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.jpg" alt="Offline-grade reliability" width="22%"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.jpg" alt="Your shot, your name on it" width="22%"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.jpg" alt="Uploading an ID? Say why" width="22%">
  <br>
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5.jpg" alt="Fill, stroke, your style" width="22%"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/6.jpg" alt="Any color, exactly yours" width="22%"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/7.jpg" alt="Density and angle, easy to adjust" width="22%"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/8.jpg" alt="Save it once, reuse forever" width="22%">
</p>

## Features

- **Text and image marks** — a signature, a logo, or a short purpose line.
- **Style** — color, fill or stroke, typeface, size, opacity, and angle. Live on the photo.
- **Layout** — horizontal and vertical spacing, plus tile or single placement.
- **Templates** — save a line once and reuse it on the next batch.
- **Batch** — pick several photos, keep the same mark, export them together. On Android, the folder button opens Files for images that do not appear in the gallery.
- **Clean export** — JPEG or PNG. All EXIF, including location, is stripped.

## Usage

For ID photos, proofs, and other images you have to send. A line such as *This photo is for XX, for XXX only* is enough. Keep opacity low so the important part stays readable.

## Privacy

Easy Watermark does not collect analytics, device IDs, or crash reports. There is no third-party tracking SDK.

On Android 10 and later, choosing a photo is the only permission the app needs. Android 9 and below still require storage access to read and save images.

See the [Privacy Policy](PrivacyPolicy.md).

## Get the app

Use a developer-run channel:

| Channel | Notes |
|---|---|
| [App Store](https://apps.apple.com/app/id6806811093?ppid=63758788-fefa-48c2-90c4-945f1db35855) | iOS |
| [Google Play](https://play.google.com/store/apps/details?id=me.rosuh.easywatermark) | Paid edition, same code — supports ongoing development |
| [GitHub Releases](https://github.com/rosuH/EasyWatermark/releases) | Latest APK + unsigned Desktop (Linux / Windows / macOS arm64) |
| [F-Droid](https://f-droid.org/packages/me.rosuh.easywatermark/) | Earlier MIT releases only |

Listings elsewhere are unofficial. On Android, check the package name `me.rosuh.easywatermark` before you install.

## License and contributions

Easy Watermark is source-available under [MITNC-1.0](LICENSE), which excludes Anthropic and related parties. Earlier MIT releases and pre-existing contributions from other authors retain their [MIT terms](docs/legacy-MIT.txt). [Third-party materials](THIRD_PARTY_NOTICES.md) and the design assets credited below keep their own terms.

Issues and pull requests are welcome. Translations go through [Weblate](https://hosted.weblate.org/engage/easywatermark/).

Bugs that cannot be reported in-app (there is no crash reporter) can be mailed to [hi@rosuh.me](mailto:hi@rosuh.me).

## Credit

**Design**

- Interface by [@tovi](https://www.figma.com/@tovi). The UI and related design assets remain his — please do not reuse them without permission.

**Libraries**

- [Coil](https://github.com/coil-kt/coil) — gallery, filmstrip, and other UI thumbnails
- [Material Components for Android](https://github.com/material-components/material-components-android)
