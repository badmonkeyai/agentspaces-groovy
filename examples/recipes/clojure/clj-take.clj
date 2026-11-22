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

;; A bounded take claims one entry; completion removes it and publishes its result.
(let [id (str (UUID/randomUUID))]
  (.write recipe-input (ClojureRecipeProtocol$Item. id "task" 7) recipe-lease)
  (let [taken (.take recipe-input (recipe-matching ClojureRecipeProtocol$Item "id" id)
                     (Lease/of (Duration/ofSeconds 10)) (Duration/ofSeconds 1))]
    (if (.isPresent taken)
      (let [claim (.get taken) result (ClojureRecipeProtocol$Result. id 14)]
        (.complete recipe-input claim result recipe-lease)
        {:status "completed" :result result})
      {:status "not ready" :next "No matching task was claimed."})))
