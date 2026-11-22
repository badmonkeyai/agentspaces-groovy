;; Copyright 2026 Bad Monkey, Inc. Apache-2.0.
(import '(ai.badmonkey.agentspaces.api.ad AssetCard ModelCard))
(import '(java.util.function Predicate))
(def recipe-discovery (.discovery (aspace-group "shop")))
(def recipe-all (reify Predicate (test [_ advertisement] true)))
{:assets (vec (.find recipe-discovery AssetCard recipe-all))
 :models (vec (.find recipe-discovery ModelCard recipe-all))}
