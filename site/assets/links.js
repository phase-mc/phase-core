// The site's outside links that are not live yet: the one place where they are switched on.
//
// Paste a full https:// address between the quotes. While a value is empty (or is not an https address), its
// blocks are not on the page at all: no button, no text, no promise. They wait in <template data-when="...">.

// «Поддержать автора» / "Support the author": the author's page at a donation service.
// Shows a section on both home pages and a link in every footer. Voluntary only: no rewards, no paid features.
export const SUPPORT_URL = '';

// The mod on CurseForge. Shows a line under the download buttons (both home pages, both download pages).
// Paste this address once its Files tab really gives the files out (on 2027-01-01 they are still in manual review):
//   https://www.curseforge.com/minecraft/mc-mods/phase-core
export const CURSEFORGE_URL = '';

// The hosting partner's affiliate link. Shows a block marked as an ad on both server pages and replaces
// the sentence that says the page has no ads. The page names the partner by the address's host.
export const HOSTING_URL = '';
