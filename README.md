# DisableFlagSecure — Selective Edition

Fork of LSPosed/DisableFlagSecure. Original system and OEM scope remains unchanged.

## Usage

1. Install this fork, disable any separately installed original module, and enable this module in LSPosed using only its recommended system scope.
2. Open DisableFlagSecure from the launcher. Wait for the LSPosed service connection.
3. Select Disabled, Selected apps only, or All apps (original behavior).
4. In selected mode, search and select installed primary-user applications.
5. Save to update the allowlist. Selected applications are sorted first. The system hook observes remote configuration updates and requests a secure-surface refresh. If a window does not refresh, force-stop and reopen the affected app. Switching to or from All apps requires a reboot. Do not treat saved configuration as live hook status.

## Modes and limitations

- Disabled is the default. A failed configuration read leaves protections intact for that process.
- Selected mode changes the system window-level FLAG_SECURE decision for allowlisted package + UID pairs. It preserves device-policy and Android 15+ sensitive-content checks when supported by the platform, and otherwise fails closed. It never enables the original global capture, virtual display or OEM-wide bypasses. The optional **Disable capture detection** switch (off by default) suppresses AOSP screenshot delivery on Android 14+ and recording detection on Android 15+ for selected applications. Android recording detection is UID-wide; all packages sharing a UID must be selected. Changes are read dynamically, although already-delivered recording states may require reopening the app or restarting recording. The proprietary OPlus recorder monitor in upstream has no target identity at registration and is not disabled in Selected mode. Global mode retains upstream OPlus behavior.
- Global mode restores the upstream behavior, including its global screenshot and recording detection bypasses and OEM hooks. Explicit confirmation is required.
- Non-global modes use a persistent selective window hook and a remote preference listener. Changes between Disabled and Selected and allowlist edits do not require reboot after installing and activating this version. Existing surfaces are refreshed through WMS where available; verify screenshot protection after deselection and force-stop affected apps if needed. Reboot is required when switching to/from Global because upstream global hooks are installed at process startup.
- Selected mode does not guarantee capture of separately secure SurfaceViews, DRM, overlays, work profiles, or proprietary OEM restrictions. Only the primary Android user is supported. Package/UID reuse or shared-UID packages are not a cryptographic identity boundary; review selections after reinstalling apps.
- No Internet permission is requested. Installed app enumeration is local; configuration uses the framework's remote preferences.
- Targets Android 12–16 per upstream. Selective behavior on OEM ROMs must be tested on-device. If remote preferences are unavailable during early boot, the process remains disabled until reboot.
- Hot reload is disabled to avoid stale layer state after updating the module.

## Validation

Test with two independent FLAG_SECURE test apps. Select only one; reboot; verify the selected window can be captured and the other remains protected in screenshots, screen recording, split screen and transitions. Test Disabled and Global modes separately, rebooting between modes. Verify managed-profile and device-policy restrictions in Selected mode. Verify OxygenOS long screenshot behavior separately.

Original upstream license applies.
