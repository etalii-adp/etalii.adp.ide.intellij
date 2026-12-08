# The bindings of ADP's tool definitions

Every binding a tool definition under etalii.adp's `definitions/` names, with the grammars beside it and the example documents of its module or definitions folder, copied so that the library is tried on the bindings tool engineers use (etalii.adp spec 108, FR-013 and FR-014). Paths are kept under the name of the repository each file comes from.

| | |
| --- | --- |
| etalii.adp | [`definitions/`](https://github.com/etalii-adp/etalii.adp/tree/93afc64ad5a02074308fea1d1126a02651f857fe/definitions), commit `93afc64ad5a02074308fea1d1126a02651f857fe` |
| etalii.adp.ide.standalone | [`src/diagrams/`](https://github.com/etalii-adp/etalii.adp.ide.standalone/tree/967a6866644bfedf93b6a81bae27697e67f05579/src/diagrams), commit `967a6866644bfedf93b6a81bae27697e67f05579` |
| Licence | Apache License 2.0 (`Apache-2.0`), Copyright © Peter Vrenken 2026. Third-party example data keeps the licence file vendored beside it in its source. |

These files are never edited here; `CorpusUnchangedTest` compares each with its line in `SHA256SUMS`, and `scripts/sync-fbl-corpus.sh` copies them again with the corpus.

## Bindings

| Repository | Binding | Fragment | Named by |
| --- | --- | --- | --- |
| etalii.adp | `definitions/designers/hierarchical-requirement.fbl` | `markdown` | `definitions/designers/hierarchical-requirement.des` |
| etalii.adp | `definitions/designers/knowledge.fbl` | `json` | `definitions/designers/knowledge.des` |
| etalii.adp | `definitions/designers/knowledge.fbl` | `xml` | `definitions/designers/knowledge.des` |
| etalii.adp | `definitions/designers/knowledge.fbl` | `yaml` | `definitions/designers/knowledge.des` |
| etalii.adp | `definitions/designers/post-incident-review.fbl` | `markdown` | `definitions/designers/post-incident-review.des` |
| etalii.adp | `definitions/designers/prompt-queue.fbl` | `markdown` | `definitions/designers/prompt-queue.des` |
| etalii.adp | `definitions/diagrams/agent-activity-diagram.fbl` | `aad` | `definitions/diagrams/agent-activity-diagram.dis` |
| etalii.adp | `definitions/diagrams/openslo-slo.fbl` | `openslo` | `definitions/diagrams/openslo-slo.dis` |
| etalii.adp | `definitions/diagrams/value-stream-map.fbl` | `vsm` | `definitions/diagrams/value-stream-map.dis` |
| etalii.adp.ide.standalone | `src/diagrams/agent-behavior-modelling/backend/EtAlii.Adp.Diagram.AgentBehaviorModelling/agent-behavior-modelling.fbl` | `abm` | `definitions/diagrams/agent-behavior-modelling.dis` |
| etalii.adp.ide.standalone | `src/diagrams/ansible-structure/backend/EtAlii.Adp.Diagram.AnsibleStructure/ansible-structure.fbl` | `ansible` | `definitions/diagrams/ansible-structure.dis` |
| etalii.adp.ide.standalone | `src/diagrams/azure-devops-pipeline/backend/EtAlii.Adp.Diagram.AzureDevOpsPipeline/azure-devops-pipeline.fbl` | `pipeline` | `definitions/diagrams/azure-devops-pipeline.dis` |
| etalii.adp.ide.standalone | `src/diagrams/c4/backend/EtAlii.Adp.Diagram.C4/structurizr.fbl` | `workspace` | `definitions/diagrams/c4-component.dis` |
| etalii.adp.ide.standalone | `src/diagrams/c4/backend/EtAlii.Adp.Diagram.C4/structurizr.fbl` | `workspace` | `definitions/diagrams/c4-container.dis` |
| etalii.adp.ide.standalone | `src/diagrams/c4/backend/EtAlii.Adp.Diagram.C4/structurizr.fbl` | `workspace` | `definitions/diagrams/c4-context.dis` |
| etalii.adp.ide.standalone | `src/diagrams/c4/backend/EtAlii.Adp.Diagram.C4/structurizr.fbl` | `workspace` | `definitions/diagrams/c4-deployment.dis` |
| etalii.adp.ide.standalone | `src/diagrams/c4/backend/EtAlii.Adp.Diagram.C4/structurizr.fbl` | `workspace` | `definitions/diagrams/c4-dynamic.dis` |
| etalii.adp.ide.standalone | `src/diagrams/c4/backend/EtAlii.Adp.Diagram.C4/structurizr.fbl` | `workspace` | `definitions/diagrams/c4-system-landscape.dis` |
| etalii.adp.ide.standalone | `src/diagrams/causal-loop-diagram/backend/EtAlii.Adp.Diagram.CausalLoopDiagram/causal-loop-diagram.fbl` | `cld` | `definitions/diagrams/causal-loop-diagram.dis` |
| etalii.adp.ide.standalone | `src/diagrams/databricks/backend/EtAlii.Adp.Diagram.Databricks/databricks.fbl` | `configuration` | `definitions/diagrams/databricks-bundle.dis` |
| etalii.adp.ide.standalone | `src/diagrams/databricks/backend/EtAlii.Adp.Diagram.Databricks/databricks.fbl` | `configuration` | `definitions/diagrams/databricks-job.dis` |
| etalii.adp.ide.standalone | `src/diagrams/databricks/backend/EtAlii.Adp.Diagram.Databricks/databricks.fbl` | `configuration` | `definitions/diagrams/databricks-pipeline.dis` |
| etalii.adp.ide.standalone | `src/diagrams/dependency-graph/backend/EtAlii.Adp.Diagram.DependencyGraph/dependency-graph.fbl` | `dgr` | `definitions/diagrams/dependency-graph.dis` |
| etalii.adp.ide.standalone | `src/diagrams/dotnet-dependency-graph/backend/EtAlii.Adp.Diagram.DotNetDependencyGraph/dotnet-dependency-graph.fbl` | `solution` | `definitions/diagrams/dotnet-dependency-graph.dis` |
| etalii.adp.ide.standalone | `src/diagrams/functional-decomposition-graph/backend/EtAlii.Adp.Diagram.FunctionalDecompositionGraph/functional-decomposition-graph.fbl` | `fdg` | `definitions/diagrams/functional-decomposition-graph.dis` |
| etalii.adp.ide.standalone | `src/diagrams/gartner-hype-cycle-graph/backend/EtAlii.Adp.Diagram.GartnerHypeCycleGraph/gartner-hype-cycle-graph.fbl` | `ghg` | `definitions/diagrams/gartner-hype-cycle-graph.dis` |
| etalii.adp.ide.standalone | `src/diagrams/helm-chart/backend/EtAlii.Adp.Diagram.HelmChart/helm-chart.fbl` | `chart` | `definitions/diagrams/helm-chart.dis` |
| etalii.adp.ide.standalone | `src/diagrams/mindmap/backend/EtAlii.Adp.Diagram.Mindmap/mindmap.fbl` | `mindmap` | `definitions/diagrams/mindmap.dis` |
| etalii.adp.ide.standalone | `src/diagrams/rdf/backend/EtAlii.Adp.Diagram.Rdf/w3c-turtle.fbl` | `turtle` | `definitions/diagrams/w3c-owl.dis` |
| etalii.adp.ide.standalone | `src/diagrams/rdf/backend/EtAlii.Adp.Diagram.Rdf/w3c-turtle.fbl` | `turtle` | `definitions/diagrams/w3c-rdf.dis` |
| etalii.adp.ide.standalone | `src/diagrams/rdf/backend/EtAlii.Adp.Diagram.Rdf/w3c-turtle.fbl` | `turtle` | `definitions/diagrams/w3c-shacl.dis` |
| etalii.adp.ide.standalone | `src/diagrams/rdf/backend/EtAlii.Adp.Diagram.Rdf/w3c-turtle.fbl` | `turtle` | `definitions/diagrams/w3c-skos.dis` |
| etalii.adp.ide.standalone | `src/diagrams/sankey/backend/EtAlii.Adp.Diagram.Sankey/sankey.fbl` | `skv` | `definitions/diagrams/sankey.dis` |
| etalii.adp.ide.standalone | `src/diagrams/sparql/backend/EtAlii.Adp.Diagram.Sparql/sparql.fbl` | `query` | `definitions/diagrams/sparql-query.dis` |
| etalii.adp.ide.standalone | `src/diagrams/supply-chain/backend/EtAlii.Adp.Diagram.SupplyChain/supply-chain.fbl` | `supply` | `definitions/diagrams/supply-chain.dis` |
| etalii.adp.ide.standalone | `src/diagrams/timeline/backend/EtAlii.Adp.Diagram.Timeline/timeline.fbl` | `timeline` | `definitions/diagrams/timeline.dis` |
| etalii.adp.ide.standalone | `src/diagrams/wardley-map/backend/EtAlii.Adp.Diagram.WardleyMap/wardley-map.fbl` | `map` | `definitions/diagrams/wardley-map.dis` |
