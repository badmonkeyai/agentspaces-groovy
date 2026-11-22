;; Copyright 2026 Bad Monkey, Inc. Apache-2.0.
(import '(com.fasterxml.jackson.databind ObjectMapper))
(def json-reader (ObjectMapper.))
(def json-row (.readValue json-reader "{\"id\":\"A\",\"quantity\":7}" java.util.Map))
;; Jackson returns Java maps: convert keys explicitly when using Clojure keywords.
(def row (into {} (map (fn [[k v]] [(keyword k) v]) json-row)))
{:row row :encoded (.writeValueAsString json-reader {"id" (:id row) "quantity" (inc (:quantity row))})}
