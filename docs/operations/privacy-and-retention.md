# Privacy and retention (skeleton)

Status: **retention periods pending approval by the organisation (controller)** — spec §8.2, §23 Q9. Do not pick periods for convenience.

| Data | Proposed handling (to validate) | Approved period |
| --- | --- | --- |
| Expired invitation records | Minimal metadata for a short operational period, then delete/anonymise. **M2 stores token hashes only and does not delete invitations yet** | pending |
| CSV staging rows | Deleted on commit or after the 2 h preview expiry (implemented in M2) | fixed by design |
| Outbox jobs and email delivery history | No recipient address stored; retention to be defined with the controller | pending |
| Validation events | Only for an agreed operational/security period. **M3 stores result, pass and credential ids and a timestamp: no client address, user agent or token; not deleted yet** | pending |
| Digital passes and validation credentials | Pass rows and credential hashes (no raw token) are kept for history; no deletion job yet | pending |
| Campaign delivery logs | As long as needed for proof of delivery and support | pending |
| Terminated member records | Per the organisation's legal obligations | pending |
| Audit events | Per documented security/accountability policy | pending |
| Apple device registrations (push tokens) | Device identifiers; retention rule required (plan §4 delta 3) | pending |

See also [`../privacy/controller-processor-assumptions.md`](../privacy/controller-processor-assumptions.md).
