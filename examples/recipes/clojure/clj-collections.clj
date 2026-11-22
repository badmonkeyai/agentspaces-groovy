;; Copyright 2026 Bad Monkey, Inc. Apache-2.0.
(def orders [{:id "A" :region "east" :amount 12.5}
             {:id "B" :region "west" :amount 40.0}
             {:id "C" :region "east" :amount 25.0}])
{:large (filterv #(>= (:amount %) 20) orders)
 :totals (into {} (map (fn [[region rows]] [region (reduce + (map :amount rows))])
                       (group-by :region orders)))}
