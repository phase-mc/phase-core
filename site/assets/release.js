// The installer's address: the one place the site learns where to download Phase Core.
//
// When the GitHub release is published, paste the link of its Windows installer (the release page,
// Assets, right-click the .exe, Copy link address), for example
//   https://github.com/<owner>/<repo>/releases/download/v0.12.0/Phase.Core_0.12.0_x64-setup.exe
// GitHub puts a dot in place of the space in the file name (Phase Core_0.12.0_x64-setup.exe).
//
// While RELEASE_URL is empty, every download button ([data-release]) stays as the page writes it:
// disabled, labelled «Скоро» / "Soon", with no link behind it.
export const RELEASE_URL = 'https://github.com/phase-mc/phase-core/releases/download/v0.12.0/Phase.Core_0.12.0_x64-setup.exe';
export const RELEASE_VERSION = '0.12.0';
