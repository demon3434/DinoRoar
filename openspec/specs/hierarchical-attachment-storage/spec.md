# hierarchical-attachment-storage Specification

## Purpose
Defines the hierarchical storage scheme (YYYY/MM subdirectories), legacy smooth migration logic, and recursive orphan/empty folder cleanup for DinoRoar diary attachment files.

## Requirements

### Requirement: Hierarchical Directory Storage for Uploads
The system SHALL save newly uploaded attachments into a subfolder structure formatted as `YYYY/MM` based on the server's UTC creation time.

#### Scenario: Successful upload saves file to YYYY/MM directory
- **WHEN** a user uploads a new attachment file
- **THEN** the system creates the corresponding `uploads/attachments/YYYY/MM/` directory if it does not exist, saves the file in that directory, and records its path in the database

### Requirement: Legacy File Smooth Migration
The system SHALL provide a migration mechanism to scan untargeted legacy files in `uploads/attachments/` root folder, move them into their respective `YYYY/MM` directories, and update database records accordingly.

#### Scenario: Running smooth migration moves legacy files to subdirectories
- **WHEN** the migration process is executed on legacy attachment files in the root folder
- **THEN** each legacy file is moved to its corresponding `YYYY/MM` subdirectory based on its creation timestamp, and the database `file_path` field is updated

### Requirement: Recursive Cleanup for Orphaned Files and Empty Folders
The cleanup service SHALL recursively scan all subdirectories under `uploads/attachments/` to purge untracked orphan files, delete stale unlinked attachments older than 24 hours, and clean up empty directories.

#### Scenario: Cleanup removes orphan file in deep subdirectory
- **WHEN** the orphan cleanup routine runs and finds a file in a subdirectory that is not recorded in the database
- **THEN** the system removes the file and cleans up any empty subdirectories left behind
