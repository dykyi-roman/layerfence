# Changelog

## [Unreleased]

## [1.1.0]

### Added

- Violations that appear while you work are marked `new` in the panel. If their code is not on the screen, a message names the files, and **Show** opens the panel
- **Mark All as Seen** in the panel removes the `new` marks
- Deptrac also runs once when the project opens
- The settings page offers a ready command for the PHP interpreter of the project: Docker Compose, a Docker image or PHP on this computer

### Changed

- The settings page no longer jumps to the answer of the **Test** button after you have scrolled away from it

## [1.0.1]

### Fixed

- The settings page is no longer wider than its window, and it scrolls to the answer of the **Test** button
- PhpStorm no longer advises a restart after you turn the plugin off
- A message about a failed analysis goes away as soon as everything is checked again

## [1.0.0]

### Added

- Violations of Deptrac layer rules are marked in the editor, with the rule they break
- A panel lists all violations of the project, grouped by layers
- Deptrac runs when PHP files change, in PhpStorm or in another program, and on request
- Settings for the command, several config files and path mappings, with a button that tests them
- Deptrac can be installed on this computer, in a Docker container or inside WSL
