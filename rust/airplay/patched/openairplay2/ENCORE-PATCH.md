# encore's changes to openairplay2 0.5.0 (MIT)

Tests and the lock file were left out; the library is unchanged except:

1. `src/session.rs`: the event, control and data sockets of a session bind to the unspecified address of the
   control connection's family instead of its exact local address — binding to an IPv6 link-local address
   (no scope id) failed with EINVAL ("SETUP failed: Invalid argument"), and iPhones connect over link-local.
2. `src/server.rs`: the local address of a connection is given back as IPv4 when it is an IPv4-mapped one.
