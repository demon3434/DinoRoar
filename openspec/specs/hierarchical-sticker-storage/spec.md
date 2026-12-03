# hierarchical-sticker-storage Specification

## Purpose
Defines the hierarchical directory storage architecture (`series_{series_id}/`), legacy flat sticker smooth migration, and recursive orphan file & empty directory cleanup for DinoRoar sticker image assets.

## Requirements

### Requirement: Hierarchical Directory Storage for Sticker Assets
The system SHALL save newly uploaded or imported sticker image files into a subdirectory structure formatted as `series_{series_id}/` based on the sticker's integer series ID.

#### Scenario: Successful upload saves sticker image to series_{series_id} directory
- **WHEN** an admin uploads or imports a new sticker image for series ID 2
- **THEN** the system creates the corresponding `uploads/stickers/series_2/` directory if it does not exist, saves the file in that subdirectory, and records its path in `sticker_configs.image_url` as `/static/uploads/stickers/series_2/<filename>`

### Requirement: Legacy Flat Sticker File Smooth Migration
The system SHALL provide a migration mechanism to scan legacy flat files stored in the `uploads/stickers/` root directory, move them into their respective `series_{series_id}/` directories based on database bindings, and update database records accordingly.

#### Scenario: Legacy migration moves flat files to series subdirectories
- **WHEN** the legacy sticker migration process is executed
- **THEN** each un-subdirectoried sticker file in `uploads/stickers/` is moved to `uploads/stickers/series_{series_id}/`, and the database `image_url` field is updated with the new relative path

### Requirement: Recursive Cleanup for Orphan Sticker Files and Empty Directories
The cleanup service SHALL recursively scan all subdirectories under `uploads/stickers/` to purge unreferenced orphan image files not bound to active database records and remove empty directories.

#### Scenario: Cleanup removes orphan file in series subdirectory
- **WHEN** the orphan cleanup routine runs and detects a file in a `series_{series_id}/` subdirectory that is not recorded in `sticker_configs.image_url`
- **THEN** the system removes the file and deletes any empty subdirectories left behind
