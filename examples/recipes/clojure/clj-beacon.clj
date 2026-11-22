;; Copyright 2026 Bad Monkey, Inc. Apache-2.0.
(import '(ai.badmonkey.agentspaces.beacon BeaconDocumentSource BeaconServer))
(import '(java.net InetSocketAddress))
;; Managed by this cell: Stop closes the HTTP server. Loopback is for local peers.
(let [source (BeaconDocumentSource/of (.node fleet) (.identity fleet))
      beacon (BeaconServer. source 50.0 nil)]
  (.manage console beacon)
  (.start beacon (InetSocketAddress. "127.0.0.1" 0))
  {:beacon-url (str (.url beacon))})
