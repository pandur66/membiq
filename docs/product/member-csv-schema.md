# Member CSV schema (implemented in M2 — spreadsheet fields not yet confirmed)

Derived from spec §4.2 with decisions D7/D8. The organisation's real spreadsheet fields (spec §23 Q3) are **pending**;
this schema is confirmed only once they are checked against it.

- UTF-8 (optional BOM); comma delimiter by default, semicolon if detected or selected; headers as below; whitespace trimmed.
- `membership_number` is a string (leading zeros preserved). Maximum file size and row count are configurable.
- Malformed rows are rejected with row number and reason. Nothing is committed before a preview and confirmation.

| Column | Required | Notes |
| --- | --- | --- |
| `membership_number` | Yes | Unique within the organisation; the only match key (D7) |
| `first_name` | Yes | |
| `last_name` | Yes | |
| `email` | Yes | Used for invitations; a shared email is a warning, not a rejection (D7) |
| `status` | No | `ACTIVE`, `SUSPENDED`, `EXPIRED`, `TERMINATED`. If absent, the administrator must explicitly confirm `ACTIVE` (D8) |
| `valid_until` | No | Date, **ISO `YYYY-MM-DD` only** (e.g. `2027-12-31`). Excel in pt-PT may show or save `DD/MM/YYYY`: format the column as text first |
| `external_reference` | No | Source-system reference |

Modes: **create only** (reject rows whose membership number already exists) and **update matching** (update by
`membership_number`, with a preview of changes). Do not import sensitive or unnecessary fields.

## Behaviour (decisions in [ADR 0010](../architecture/decisions/0010-csv-import-invitations-and-outbox.md))

- Download the header-only template from the **Importar** screen (comma or semicolon). Save from Excel as **CSV UTF-8**.
- Limits: 1 MiB and 2000 data rows per file (`membiq.import.*`). Row numbers match the spreadsheet (header = row 1).
- Unknown columns are ignored with a warning. Blank optional cells do not clear stored values in update mode.
- A membership number repeated in the file rejects every occurrence. A shared email is only a warning.
- Rows with errors are listed with row, field, stable code and a pt-PT message; they are skipped only if the administrator confirms.
- Rows without `status` become `ACTIVE` only after explicit confirmation. Update mode rejects numbers that do not exist.
- Error codes: `REQUIRED_FIELD`, `TOO_LONG`, `INVALID_EMAIL`, `INVALID_STATUS`, `INVALID_DATE`, `SUSPICIOUS_VALUE`, `INVALID_CHARACTER`,
  `COLUMN_COUNT_MISMATCH`, `DUPLICATE_IN_FILE`, `MEMBERSHIP_NUMBER_EXISTS`, `MEMBERSHIP_NUMBER_NOT_FOUND`,
  `STATUS_TRANSITION_NOT_ALLOWED`, `INVALID_VALIDITY_PERIOD`; warnings `SHARED_EMAIL`, `COLUMN_IGNORED`.
  File-level errors: `CSV_EMPTY`, `CSV_INVALID_ENCODING`, `CSV_MALFORMED`, `CSV_MISSING_COLUMNS`, `CSV_DUPLICATE_COLUMN`, `CSV_TOO_MANY_ROWS`,
  `FILE_TYPE_NOT_ALLOWED`, `FILE_NOT_TEXT`, `PAYLOAD_TOO_LARGE`.
