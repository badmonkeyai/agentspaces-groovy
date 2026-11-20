/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console


import java.nio.file.*

/** Source-only tutorials; configuration and execution start only on explicit Run. */
class NotebookTemplates {
    static Map simple(String source = "// Write Groovy here, then click Run notebook.\nprintln 'Hello from Groovy'\n") {
        Map doc=WorkspaceStore.empty();doc.title='Simple Groovy';doc.layout.mode='simple'
        doc.blocks=[WorkspaceStore.block('code','Groovy script',source)];doc
    }
    static Map tutorial() {
        Map doc=WorkspaceStore.empty();doc.title='Getting started: shared shop'
        doc.session.defaultGroup='shop';doc.layout.template='orders'
        doc.layout.browser=[group:'shop',space:'catalogue',type:'shop.Product']
        doc.layout.spaceTypes=[catalogue:'shop.Product',orders:'shop.Shipment']
        doc.blocks=[
            WorkspaceStore.block('markdown','Welcome', '# Build a tiny shared shop\nClick **▶ Run notebook** at the top. It starts a local peer, creates a catalogue, starts a shipping worker, and sends an order.\n\nThe **Objects** table on the right shows three products. Click a product for details. Right-click **catalogue** in the left menu, or click **+ New object**, to add one with a form.\n\nNothing runs until you click Run. This example uses local development security.'),
            WorkspaceStore.block('code','Types','package shop\nrecord Product(String sku, String name, int stock, double price) {}\nrecord Order(String orderId, String item) {}\nrecord Shipment(String orderId, String item, String by) {}\n'),
            WorkspaceStore.block('markdown','Seed shared data','## 1. Put objects in a space\nA **space** contains typed objects under a write lease. These products stay visible for ten minutes. The block avoids inserting them again when you rerun the notebook.\n\nSelect **shop → Spaces → catalogue** on the left to browse them. The right-hand type selector chooses which objects to show.'),
            WorkspaceStore.block('code','Create a catalogue', "import shop.Product\ndef catalogue = group('shop').space('catalogue')\nif (catalogue.readAll(Template.of(Product), 1).empty) {\n    [new Product('kite', 'Pocket kite', 12, 19.5d),\n     new Product('compass', 'Trail compass', 8, 34.0d),\n     new Product('mug', 'Camp mug', 24, 12.0d)].each { product ->\n        catalogue.write(product, ai.badmonkey.agentspaces.api.space.Lease.of(Duration.ofMinutes(10)))\n    }\n}\nprintln 'Catalogue ready. Browse catalogue → shop.Product on the right.'\n"),
            WorkspaceStore.block('markdown','Start a worker','## 2. Keep a worker running\nThis worker takes orders and writes shipments. Its block stays **active** after evaluation returns. Use **Stop block** to stop it, or edit and rerun the cell to replace it.\n\n**Run notebook** includes enabled worker cells. Opening the notebook never starts them.'),
            WorkspaceStore.block('code','Fulfiller (start explicitly)', "import shop.Order\nimport shop.Shipment\nbind agent('fulfiller', description: 'Ships orders from this notebook') {\n    take(Order, space: 'orders', lease: '30s', returns: Shipment) { Order order ->\n        println \"Shipping \${order.orderId()}\"\n        new Shipment(order.orderId(), order.item(), 'groovy-console')\n    }\n}\n"),
            WorkspaceStore.block('markdown','Send work','## 3. Send an order and inspect the reply\nThe next block writes one order, then waits up to five seconds for a shipment. Orders can disappear quickly because a worker takes them. **Shipments** stay in the orders space.\n\nTo see a reply on the right, select **orders**, then **shop.Shipment**. The **Events** tab shows observed writes and completions. Execution output appears below the editors.'),
            WorkspaceStore.block('code','Send one order', "import shop.Order\nimport shop.Shipment\ngroup('shop').space('orders').write(new Order(UUID.randomUUID().toString(), 'kite'), ai.badmonkey.agentspaces.api.space.Lease.of(Duration.ofSeconds(60)))\nprintln group('shop').space('orders').read(Template.of(Shipment), Duration.ofSeconds(5))\n"),
            WorkspaceStore.block('code','Read shipments',"import shop.Shipment\ngroup('shop').space('orders').readAll(Template.of(Shipment), 200)\n"),
            WorkspaceStore.block('markdown','Keep exploring','## Next steps\n- Insert a **Code** or **Markdown** cell using the + buttons between cells.\n- **Shift+Enter** runs a code cell and selects the next one.\n- Open **New notebook** for another peer, or **Simple Groovy** for one large script editor.\n- Select a product and right-click **New object from these values** to draft another. The form creates a new object; it does not change the original.\n- Save your notebook. **Reset Context** is required after changing a record definition.\n- To connect a second peer, use the current notebook bind address as a seed in its YAML. The checked-in worker and producer examples already share matching addresses.')
        ]
        doc.blocks.find{it.title=='Types'}.role='setup'
        doc.blocks.find{it.title.startsWith('Fulfiller')}.role='worker'
        doc
    }
    static Path localConfiguration() {
        int port=new ServerSocket(0).withCloseable{it.localPort}
        Path yaml=Files.createTempFile('groovy-notebook-', '.yaml');yaml.toFile().deleteOnExit()
        Files.writeString(yaml,"""agentspaces:
  bind: 127.0.0.1:$port
  tick-millis: 200
  content:
    enabled: true
    store:
      backends: [memory]
  pdt:
    enabled: true
    store:
      kind: memory
  security:
    profile: dev-local
  groups:
    - name: shop
      founding: groovy-console-orders-v1
      spaces:
        - name: catalogue
          settle-window-millis: 100
        - name: orders
          settle-window-millis: 100
""")
        yaml
    }
}
