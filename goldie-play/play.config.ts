/**
 * Play Store phone tiles. Not a GoldieConfig — goldie only knows iPhone 6.9"
 * and 17-pro bezels. This file documents the Play pipeline next to the
 * scripts that actually capture and compose.
 *
 * Capture: ./capture-play.sh (debug build, store-seed hook, run-as state).
 * Framing: ./frame-play.sh — the v5 Play design (store-template/frame.html),
 * not the engine's scripts/frame-play.py magazine layout.
 * Copy / theme / scene list: ../goldie/shared.ts
 * Studio preview: goldie studio (localhost:4321) → top bar Play Store.
 * Listing UI lives in ./studio/; framed tiles in ./out/.
 */
export const play = {
  width: 1080,
  height: 1920,
  avd: "EWM_API35", // 1080×2400 @420 native; pinned to 1080×1920
  packageId: "me.rosuh.easywatermark.debug",
  activity: "me.rosuh.easywatermark.ui.MainActivity",
  density: 420,
};
