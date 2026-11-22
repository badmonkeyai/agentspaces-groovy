;; Copyright 2026 Bad Monkey, Inc. Apache-2.0.
(import '(ai.badmonkey.agentspaces.groovy.console NotebookCharts))
(let [chart (NotebookCharts/plot "bar" "Regional quantities" ["East" "West" "North"] [50 25 35])]
  (.put chart "renderer" "xchart")
  chart)
