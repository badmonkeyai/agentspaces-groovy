# Two-peer orders in the Groovy Console

Written for: developers trying their first console workspace.

Build the repository with `mvn -B -ntp verify`, then launch the worker notebook:

```bash
console/bin/agentspaces-groovy-console examples/console-orders/worker.agconsole.json
```

Click **▶ Run notebook** in Worker. Its Markdown cells explain the types, the persistent product catalogue, and the shipping worker. The right-hand Objects table shows three products. Right-click `catalogue` to add a product with a form.

Choose **Open notebook / script…** and open `producer.agconsole.json` as another tab, then Run notebook in Producer. It joins the worker as a second peer and sends an order. Select `orders` on the left to see shipment replies. You can also launch Producer in a separate terminal.

With no file argument, the launcher opens a built-in standalone tutorial that chooses an available local port. `simple.agconsole.json` demonstrates the single-editor Simple Groovy mode. See [the console guide](../../docs/console.md) for worker replacement, type reset, partition recovery, the composer, and export.

These YAML files deliberately use `dev-local` and loopback TCP on ports 7751 and 7752. Use your normal secure runtime configuration when joining a real fleet. Opening either workspace performs no join or code execution.

For Java interoperability, the console test fixtures under `console/src/test/java/shop` define the same records and a plain Java `AgentSpec`/`SpaceTake` worker. `ConsolePeerTest` runs that worker on a separate TCP peer and verifies the console's typed write and decoded result. It also verifies that a late-joining Groovy worker receives existing work without a console resend.
