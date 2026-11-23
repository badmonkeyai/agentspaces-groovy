# ML runtime licence ledger

The default ML runtime uses `org.tribuo:tribuo-classification-tree:4.3.2`. Tribuo is Copyright Oracle and/or its affiliates and licensed under [Apache-2.0](https://tribuo.org/). This selection uses its pure-Java CART implementation and includes no external native ML trainer.

The following resolved runtime additions were checked against their Maven POM licences, including inherited parent declarations, on 2026-11-19:

| Artifacts | Version | Declared licence |
|---|---|---|
| Tribuo classification-tree, classification-core, core, util-onnx, data, util-tokenization, math, common-tree, regression-tree, regression-core, anomaly-libsvm, anomaly-core, common-libsvm | 4.3.2 | Apache-2.0 |
| LibSVM | 3.25 | BSD-3-Clause |
| OLCUT core and config-protobuf | 5.3.1 | BSD-2-Clause |
| Protocol Buffers Java | 3.25.6 | BSD-3-Clause |
| JLine terminal, native, reader, builtins, style, terminal-jansi | 3.27.1 | BSD |
| Jansi | 2.4.1 | Apache-2.0 |
| Commons Lang | 3.12.0 | Apache-2.0 |
| OpenCSV (also already used by the data dependencies) | 3.8 | Apache-2.0 |

Dependency jars retain their own notices. The desktop packaging tool also copies available ML-jar LICENSE/NOTICE resources into the archive. Review this ledger when changing the pinned ML graph. The Maven enforcer rejects `com.github.haifengl:*`, and the integration test verifies the retired SMILE KNN class cannot load. The former readiness-ml profile has been removed; ordinary launch and packaging include Tribuo.

The card catalog adds CART regression and one-class SVM anomaly detection using Tribuo 4.3.2. The added Tribuo and LibSVM Maven POM licence declarations were checked on 2026-11-22. These models remain non-LLM ModelCards.
