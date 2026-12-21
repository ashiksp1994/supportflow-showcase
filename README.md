# SupportFlow: showcase

**A customer-support help desk with AI that drafts and people decide.**

This repository presents SupportFlow: what it does for a business, how it is built, and a curated selection of its
source code and tests. The full project lives in a private repository.

- **Website:** the `site/` folder, deployed on Vercel (Business, Tech and Code tabs)
- **Business overview:** [docs/business.md](docs/business.md)
- **Guided demo:** [docs/guided-demo.md](docs/guided-demo.md)
- **Architecture and decisions:** [docs/tech.md](docs/tech.md)
- **Selected source and tests:** [code/](code/)

## View only

This repository has **no license**, so all rights are reserved: you may read the code here, but not copy, modify or
redistribute it. Full source access is available on request (temporary read access to the private repository).

Security-sensitive parts (sign-in, tokens, two-factor codes, bot checks, rate limits, demo limits) are described in
[docs/tech.md](docs/tech.md) but not published.

## How this repository is made

It is generated from the private repository by a script, never forked or mirrored, so no private history is here.
Only files on an allowlist are copied; a denylist and a secret scan (gitleaks) must pass before anything is pushed,
and the scan runs again on every push here. [code/SOURCE.txt](code/SOURCE.txt) names the private commit.
