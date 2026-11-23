;; Copyright 2026 Bad Monkey, Inc. Apache-2.0.
(ns agentspaces.workflow
  "Local, LLM-optional workflow definitions over the AgentSpaces binder."
  (:refer-clojure :exclude [take reduce map filter])
  (:import (ai.badmonkey.agentspaces.groovy.workflow Workflows)
           (java.util.function BiFunction)))

(def ^:private config-keys
  {"result-lease" "resultLease" "result-space" "resultSpace"
   "poll-timeout" "pollTimeout" "take-lease" "takeLease"
   "ticket-lease" "ticketLease" "accumulator-lease" "accumulatorLease"
   "key-tag" "keyTag" "logical-name" "logicalName"
   "at-least" "atLeast" "counted-by" "countedBy" "max-open" "maxOpen"})

(defn- options [value]
  (cond
    (map? value) (into {} (clojure.core/map (fn [[k v]] [(let [s (if (keyword? k) (name k) (str k))] (get config-keys s s)) (options v)]) value))
    (vector? value) (mapv options value)
    (keyword? value) (name value)
    :else value))

(defn stage
  "Body receives a record (not a converted map) and WorkflowContext.
   Reduce bodies receive accumulator and element instead."
  [verb id cue opts f]
  {:verb (name verb) :name (name id) :cue cue :options opts
   :body (reify BiFunction (apply [_ input context] (f input context)))})
(defn map [id cue opts f] (stage :map id cue opts f))
(defn filter [id cue opts predicate] (stage :filter id cue opts predicate))
(defn take [id cue opts f] (stage :take id cue opts f))
(defn notify [id cue opts f] (stage :notify id cue opts f))
(defn ordered-take [id cue opts f] (stage :orderedTake id cue opts f))
(defn join [id opts f] (stage :join id nil opts f))
(defn reduce [id accumulator cue opts f]
  (stage :reduce id cue (assoc opts :accumulator accumulator) f))
(defn workflow [spec] (Workflows/define (options spec)))
(defn start! [definition group] (.start definition group))
(defn publish! [console group definition]
  (.publishWorkflow console {"group" group} definition))
(defn current [running stage key] (.current running (name stage) (str key)))
(defn submit! [running entry] (.submit running entry))
(defn await! [submission type opts] (.await submission (options opts) type))
(defn- parameters [values]
  (into {} (clojure.core/map (fn [[k v]] [(if (keyword? k) (name k) (str k)) v]) values)))
(defn query! [context alias params opts]
  (.query context (options opts) (name alias) (parameters params)))
(defn invoke! [context alias operation params opts]
  (.invoke context (options opts) (name alias) (name operation) (parameters params)))
