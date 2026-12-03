# Security

## Reporting a vulnerability

Report suspected vulnerabilities in this repository privately to the project
maintainers. Use **Report a vulnerability** on the repository's
[Security advisories page](https://github.com/gaia-framework/gaia-android/security/advisories).
Reports submitted there are private and can be discussed with the maintainers
before a fix or advisory is published.

If that button is unavailable, email [contact@gaiaframework.com](mailto:contact@gaiaframework.com).
Do not put vulnerability details, exploit instructions, credentials, tokens or user
data in a public issue. Ordinary bugs and setup questions can be reported in public issues.

Include the following in the private report:

- The affected release tag or commit, Android version and device model.
- A minimal reproduction using synthetic data, or the code path you suspect is vulnerable.
- The observed or suspected impact and any known workaround.

Keep vulnerability details private while the report is assessed and a fix or
public advisory is coordinated. Test only servers and accounts you are authorized
to use.

## Supported versions

Security fixes are made on `develop` and shipped in the next release. Only the
latest published release receives fixes; there is no long-term maintenance for
older tags. Include the exact version in the report so the affected code can be identified.

## Scope

Issues in the GAIA server, web apps or SDKs belong in the
[GAIA Framework repository](https://github.com/gaia-framework/gaia-framework/security/advisories).
See [docs/security.md](docs/security.md) for how this app stores sessions, validates
OAuth callbacks and limits exported components.
