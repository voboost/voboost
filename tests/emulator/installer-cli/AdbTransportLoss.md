# Installer transport loss

A test scopes an IPv4 loopback relay to the positively identified direct ADB endpoint of its owned Voyemu session. The packaged CLI uses the relay serial. Guest readback keeps using the original endpoint. The relay forwards bytes unchanged and stops only its own connection.

The test acts after independent Android readback confirms a new, nonterminal operation in the expected Enforcing boot. For a fresh install this is the first restart and Android may still be starting. It closes a live CLI stream and observes a reconnect attempt while the relay still refuses connections. Independent readback in the outage confirms the original Android boot and transaction. The process must still be alive when connectivity is restored. Product-driven reboots may follow.

A single packaged CLI invocation must finish with the same transaction, a ready Android boot in Enforcing, and the operation's terminal postconditions. Install requires the signed candidate and live Cluster delivery. Uninstall requires the complete absence receipt plus independent absence. Update requires the signed candidate, retained settings and live Cluster delivery. A missed cut, changed operation or process exit fails the case and retains the original evidence for reconciliation.

The GUI install uses the same transport and Android evidence after one native accessibility action. A new ready Enforcing boot with the original terminal install report, healthy product and current Cluster delivery must accompany the completion screen in the same application. The runner releases that application and verifies normal removal and stock absence before completing this GUI scope.
