# Clojure cells and script files

Written for: console users writing Clojure alongside their Groovy notebooks.

Use **New → New Clojure File** for a single `.clj` editor, or **New Clojure
notebook** for multiple cells. Open existing `.clj` files with the Open icon or
from Project Explorer. Saving a simple Clojure editor defaults to `script.clj`;
notebooks with multiple cells use `.agconsole.json` to retain cell metadata.
The cell actions menu's **Language** submenu switches a code cell between Groovy
and Clojure. Switching preserves its text; translate the source yourself before
running it. Clojure cells use RSyntaxTextArea's Clojure lexer and folding.

Each notebook worker embeds Clojure 1.12.7. Clojure forms run only when Run is
pressed, return the final form's value, and send stdout/stderr to the existing
execution output. Definitions persist across cells in a private namespace for
that notebook's compiler generation. Reset Context clears the namespace; other
notebook workers cannot see its definitions. The existing interrupt/force-stop
worker controls apply. Projects and ZIPs retain each cell's language.

```clojure
(def shipments [{:id "S1" :slack 6} {:id "S2" :slack 30}])
(filterv #(< (:slack %) 12) shipments)
```

With the notebook peer started, `fleet` and `console` expose the existing Java
runtime and lifecycle helpers. `aspace-group` and `aspace-space` adapt the existing
Groovy bindings to one-argument Clojure functions; `aspace-space` uses the notebook's
default group. Use the normal Java Space API from Clojure:

```clojure
(import '(ai.badmonkey.agentspaces.api.space Template))
(import '(ai.badmonkey.agentspaces.groovy.console.readiness ReadinessProtocol$Shipment))
(def lane (.space (aspace-group "readiness") "shipments"))
(.readAll lane (Template/of ReadinessProtocol$Shipment) 200)
```

Groovy imports are not Clojure imports, and Clojure `def` values do not become
Groovy binding variables. Clojure results appear in Result/Objects; the existing
Variables snapshot captures Groovy bindings rather than enumerating Clojure vars.
Groovy script export rejects Clojure cells; save `.clj` source or use project/HTML
export. HTML labels Clojure source accurately and escapes it as plain code.

The runtime uses the official [Clojure Java embedding API](https://clojure.github.io/clojure/javadoc/clojure/java/api/Clojure.html)
and [load-string evaluation](https://clojure.org/reference/evaluation). Clojure and
its spec libraries carry EPL-1.0 licenses; they are separate from the Apache-2.0
Tribuo ML runtime. Dependency JARs retain their upstream license notices.

The Recipes panel now includes [Clojure recipes](../examples/recipes/clojure/README.md)
for AgentSpaces, Data, scripting, REST, and charts. Their checked-in `.clj` files
are also the source bundled into the desktop application.
