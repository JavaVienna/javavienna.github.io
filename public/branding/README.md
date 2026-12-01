# Company & speaker branding (static-site-only)

LinkedIn-style banner + icon (companies) and an auto-advancing banner slideshow (speakers) for the
detail pages. This is an **overlay owned by this site**: the exporter and the Vaadin admin know
nothing about it.

## Why it lives here (and not in `public/img/`, `content/{companies,speakers}` or `data/`)

`../exporter/02_sync.sh` rsyncs the DB export into `content/events`, `content/speakers`,
`content/companies`, `data/` and `public/img/` with `--delete`. Anything placed there is wiped on
the next content sync. Branding must survive re-exports, so:

- **Images** live under `public/branding/` — the sync only touches `public/img/`, so this directory
  is never pruned. Roq still copies all of `public/` into the static output.
- **Metadata** is one markdown file per entity in a **hidden Roq collection**
  (`content/company-branding/<slug>.md`, `content/speaker-branding/<slug>.md`). "Hidden"
  (`site.collections.*.hidden=true` in `application.properties`) means the file is **not** published
  as its own route — it is only read at build time, keyed by slug, and merged into the company /
  speaker layout. These dirs sit outside the synced `content/{companies,speakers}`.

The `Branding` CDI bean (`src/main/java/wien/java/Branding.java`) reads both hidden collections and
exposes them to the layouts as `cdi:branding.companies.get(slug)` / `cdi:branding.speakers.get(slug)`.
`<slug>` is the entity's page slug (the filename under `content/companies/<slug>.md` or
`content/speakers/<slug>.md`). No file for a slug = no branding (plain fallback header).

## Add branding for a company

1. Drop the images in `public/branding/companies/<slug>/`:
   - `banner.*` — **1128 × 191 px** (LinkedIn company cover size; reuse the LinkedIn asset).
   - `icon.*` — **300 × 300 px** (LinkedIn company logo size; PNG with transparency ideal).
2. Create `content/company-branding/<slug>.md`:
   ```
   ---
   slug: <slug>
   icon: /branding/companies/<slug>/icon.png
   banner: /branding/companies/<slug>/banner.jpg
   bannerAlt: Company Name
   linkedinUrl: https://www.linkedin.com/company/<handle>/
   # enableBranding: true     # optional override — see below
   ---
   ```
   `icon`, `banner`, `bannerAlt`, `linkedinUrl` are each optional. A banner alone renders without the
   icon overlay; no banner = no branded header (plain centred logo). `linkedinUrl` adds a "LinkedIn"
   link next to "Visit website" in the header. Paths are site-root-absolute (`/branding/...`).

   **`enableBranding` (on/off switch).** By default **company branding only shows for sponsors**
   (current or past) — it is a sponsor perk. Set `enableBranding: true` to force it on for a
   non-sponsor (e.g. a major contributor), or `enableBranding: false` to force it off for a sponsor.
   Omit it to follow the sponsor default. A branded company page also drops the top title bar + "Back"
   link so the banner is the top of the content.
3. Regenerate: `./03_generate_static_files.sh`.

## Add branding for a speaker

1. Drop one or more banner images in `public/branding/speakers/<slug>/`:
   - **1584 × 396 px** each (LinkedIn personal-profile background size; reuse the LinkedIn asset).
2. Create `content/speaker-branding/<slug>.md`:
   ```
   ---
   slug: <slug>
   intervalSeconds: 5          # auto-advance delay; optional, default 5
   bannerAlt: Speaker Name
   # enableBranding: false     # optional; speaker branding is ON by default, set false to hide
   images:
     - { src: /branding/speakers/<slug>/1.jpg, alt: "First slide caption" }
     - { src: /branding/speakers/<slug>/2.jpg, alt: "Second slide caption" }
   ---
   ```
   One image = a static banner (no auto-advance, no dots). Multiple = auto-advancing slideshow with
   clickable dots that pauses on hover. The slideshow is progressive enhancement (JS off → first
   image shows). `alt` and `bannerAlt` are optional (fall back to the speaker name). `enableBranding`
   defaults to on for speakers (no sponsor gate); set `false` to hide without deleting the file. A
   branded speaker page also drops the top title bar + "Back" link so the banner is the top.
3. Regenerate: `./03_generate_static_files.sh`.

> `greyflower-gmbh` (company) and `dominik-dorn` (speaker) ship as **placeholder** worked examples
> with generated images. Replace or remove them.
