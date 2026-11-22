;; Copyright 2026 Bad Monkey, Inc. Apache-2.0.
;; Start a peer first. Edit these targets when opening the file directly.
(import '(java.time Duration) '(java.util UUID))
(import '(ai.badmonkey.agentspaces.api.space Lease Template Matchers))
(import '(ai.badmonkey.agentspaces.groovy.console.recipes ClojureRecipeProtocol$Item ClojureRecipeProtocol$Result))
(.register console ClojureRecipeProtocol$Item)
(.register console ClojureRecipeProtocol$Result)
(def recipe-group (aspace-group "shop"))
(def recipe-input (.space recipe-group "orders"))
(def recipe-output (.space recipe-group "results"))
(def recipe-lease (Lease/of (Duration/ofSeconds 60)))
(defn recipe-matching [type field value] (.where (Template/of type) field (Matchers/eq value)))

;; The provider half can run on another peer with the same group, space and classes.
(let [id (str (UUID/randomUUID))]
  (.write recipe-input (ClojureRecipeProtocol$Item. id "request" 9) recipe-lease)
  (let [taken (.take recipe-input (recipe-matching ClojureRecipeProtocol$Item "id" id)
                     (Lease/of (Duration/ofSeconds 10)) (Duration/ofSeconds 1))]
    (when (.isPresent taken)
      (.complete recipe-input (.get taken) (ClojureRecipeProtocol$Result. id 18) recipe-lease)))
  {:request-id id
   :reply (.orElse (.read recipe-input (recipe-matching ClojureRecipeProtocol$Result "id" id)
                          (Duration/ofSeconds 1)) nil)})
