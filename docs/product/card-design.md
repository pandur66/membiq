# Card design

Direction approved 2026-12-03 (ADR 0008). Prototype (private): https://claude.ai/artifact/2PeW3XaHfwSLEbvPhESVWV

Pass content (spec §5.4): organisation display name; card label ("Cartão de Associado"); member full name; membership number;
optional validity date; opaque QR; link to the organisation's partner/discount page; support contact. **Never** email, phone,
address, sensitive categories or organisation-type details on the pass (spec §13.2).

Visual: organisation colour only on the card and member-facing pages; status always icon + text + colour. Organisation logo and
colour come from `Organization` branding (M1). Apple pass back fields also need issuer address, phone and email (plan §4 delta 2).
Final Apple/Google rendering is verified on real devices in M4/M5.
