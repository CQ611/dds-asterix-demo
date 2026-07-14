# Project-local RTI license

Drop your RTI Connext license here as:

    rti-license/rti_license.dat

It is **gitignored** (never committed). The Docker setup mounts this directory read-only
and points `RTI_LICENSE_FILE` at the file, so the license travels with the project instead
of living inside a system-wide RTI install.

Note: this directory holds *only the license*. The RTI Connext **Java** runtime
(`nddsjava.jar` + native libs + `rtiddsgen`) is separate — see `RTI_CONNEXT_HOME` in
`scripts/up.sh`. The pip `rti.connext` package does **not** provide it (that's the Python API).
