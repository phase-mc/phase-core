// The installer's address: the one place the site learns where to download Phase Core.
//
// When the GitHub release is published, paste the link of its Windows installer (the release page,
// Assets, right-click the .exe, Copy link address), for example
//   https://github.com/<owner>/<repo>/releases/download/v0.3.0/Phase.Core_0.3.0_x64-setup.exe
// GitHub puts a dot in place of the space in the file name (Phase Core_0.3.0_x64-setup.exe).
//
// While RELEASE_URL is empty, every download button ([data-release]) stays as the page writes it:
// disabled, labelled «Скоро» / "Soon", with no link behind it.
export const RELEASE_URL = '';
export const RELEASE_VERSION = '0.3.0';
