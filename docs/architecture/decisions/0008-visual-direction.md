# ADR 0008 — Visual direction and approved prototype behaviours

Status: Accepted (2026-12-03) · Plan: D17, D18

## Decision
Own Membiq direction (not the Aurum Solutions design system): neutral admin UI, single teal accent `#0B6E69`, organisation
colour only on the card and member-facing pages, Space Grotesk headings + Inter body (self-hosted), status always
icon + text + colour. Approved behaviours: both wallets in one visit, partner sees full name + masked membership number
(`•••142`), temporary login lockout after 5 failed attempts, MFA recovery codes, distinct invalid states for partners
(*Associado válido*, *Associação inativa*, *Cartão revogado*, *Cartão inválido*). The organisation may restrict partner-visible
data (spec §4.4, §23 Q6).

Prototype (private): https://claude.ai/artifact/2PeW3XaHfwSLEbvPhESVWV. Screens still to design: Communications, Wallet
integrations, Activity/audit, MFA enrolment.
