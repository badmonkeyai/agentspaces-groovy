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
;; Seed three inspectable rows without duplicating live input ids.
(doseq [[id category value] [["clj-a" "east" 10] ["clj-b" "west" 25] ["clj-c" "east" 40]]]
  (when (.isEmpty (.read recipe-input (recipe-matching ClojureRecipeProtocol$Item "id" id) (Duration/ofMillis 1)))
    (.write recipe-input (ClojureRecipeProtocol$Item. id category (int value)) recipe-lease)))
(def recipe-rows (.readAll recipe-input (Template/of ClojureRecipeProtocol$Item) 200))

;; Return a data-only report; Result/Objects and HTML export render its rows safely.
{:report "Regional quantities"
 :rows (mapv (fn [[category rows]] {:category category :count (count rows)
                                  :total (reduce + (map #(.value %) rows))})
             (sort-by key (group-by #(.category %) recipe-rows)))}
