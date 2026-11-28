# Contributing to EarthGPS

For bug fixes, include the Minecraft version, mod loader, and steps to reproduce the issue. For features, explain the player-facing behavior and where it fits in the mod.

## Commits

- Give each commit one purpose. Keep unrelated fixes and formatting changes separate.
- Write an English subject in the imperative mood. Name the area and the change, for example `fix(navigation): keep an active route after reopening the menu`.
- Use the body when a reviewer needs to understand why the change was made or what tradeoff it introduces.

## Pull requests

Describe what changes for players or server operators and how you verified it. Include screenshots for visible UI changes and list the loaders you tested. Keep documentation and both language files in sync when changing public behavior or interface text.

Use JDK 25 and run `./gradlew test build` (Windows: `.\gradlew.bat test build`) before opening a pull request.
