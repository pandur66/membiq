# Member CSV schema (proposed — spreadsheet fields not yet confirmed)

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
| `valid_until` | No | Date (format to be fixed in M2, ISO `YYYY-MM-DD` proposed) |
| `external_reference` | No | Source-system reference |

Modes: **create only** (reject rows whose membership number already exists) and **update matching** (update by
`membership_number`, with a preview of changes). Do not import sensitive or unnecessary fields.
