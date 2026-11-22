;; Copyright 2026 Bad Monkey, Inc. Apache-2.0.
(import '(java.net URI) '(java.net.http HttpClient HttpRequest HttpResponse$BodyHandlers) '(java.time Duration))
;; Explicit execution only; no credentials are included. Change this URL for your API.
(def recipe-url "https://httpbin.org/get")
(let [client (-> (HttpClient/newBuilder) (.connectTimeout (Duration/ofSeconds 5)) (.build))
      request (-> (HttpRequest/newBuilder (URI/create recipe-url)) (.timeout (Duration/ofSeconds 10)) (.GET) (.build))
      response (.send client request (HttpResponse$BodyHandlers/ofString))]
  {:status (.statusCode response) :body (subs (.body response) 0 (min 32768 (count (.body response))))})
