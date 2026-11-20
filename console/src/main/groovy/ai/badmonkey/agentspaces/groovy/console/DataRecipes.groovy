/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

class DataRecipes {
    static final List<Map> ENTRIES=[
        [id:'data-objects',title:'Working with Data',summary:'Write customers, orders, and inventory as different record types, with leases and tags; browse each type.'],
        [id:'data-map',title:'Map / enrich orders',summary:'Read orders and customer reference data from a space, then write enriched orders to the output space.'],
        [id:'data-filter',title:'Filter / eligible orders',summary:'Read a batch, retain open orders worth at least 100, and write typed eligible orders to the output space.'],
        [id:'data-reduce',title:'Reduce / revenue by customer',summary:'Read orders, group by customer, and write count/amount summary objects to the output space.'],
        [id:'data-report',title:'Generate an HTML report',summary:'Read orders and customers, create an escaped HTML sales report, and store the report object in the output space.']
    ].asImmutable()
    static List<Map> build(String id,String group,String input,String output){
        if(!group||!input||!output)throw new IllegalArgumentException('Choose an input group/space and an existing output space.')
        Map entry=ENTRIES.find{it.id==id};if(entry==null)throw new IllegalArgumentException('Unknown data recipe')
        String ns='datarecipes.r'+UUID.randomUUID().toString().replace('-','')
        String types='''record Customer(String id, String name, String region, boolean active) {}
record SalesOrder(String id, String customerId, BigDecimal amount, String status) {}
record Inventory(String sku, int available, double price) {}
record EnrichedOrder(String id, String customer, String region, BigDecimal amount) {}
record EligibleOrder(String id, String customerId, BigDecimal amount) {}
record Revenue(String customerId, int orders, BigDecimal amount) {}
record Report(String id, String format, String body, int rowCount) {}
'''
        String setup="""import ${ns}.*
import ai.badmonkey.agentspaces.api.space.Lease
import java.time.Duration
// Each run isolates its sample batch with an explicit tag, retaining prior runs.
def source = group(${SnippetFactory.literal(group)}).space(${SnippetFactory.literal(input)})
def batch = UUID.randomUUID().toString()
source.write(new Customer('c1', 'Mina & Co', 'EU', true), Lease.of(Duration.ofMinutes(10)), [batch: batch])
source.write(new Customer('c2', 'Omar', 'US', true), Lease.of(Duration.ofMinutes(10)), [batch: batch])
source.write(new SalesOrder('o1', 'c1', 120.00G, 'OPEN'), Lease.of(Duration.ofMinutes(10)), [batch: batch])
source.write(new SalesOrder('o2', 'c2', 80.00G, 'CLOSED'), Lease.of(Duration.ofMinutes(10)), [batch: batch])
source.write(new SalesOrder('o3', 'c1', 50.00G, 'OPEN'), Lease.of(Duration.ofMinutes(10)), [batch: batch])
source.write(new Inventory('kite', 12, 19.5d), Lease.of(Duration.ofMinutes(10)), [batch: batch])
// Keep only this recipe's batch id in the shared binding.
batch_${ns.tokenize('.').last()} = batch
println 'Sample batch: ' + batch
"""
        String prefix="""import ${ns}.*
import ai.badmonkey.agentspaces.api.space.Lease
import java.time.Duration
import ai.badmonkey.agentspaces.api.space.Template
// Bounded, non-consuming reads of this recipe's sample batch.
def source = group(${SnippetFactory.literal(group)}).space(${SnippetFactory.literal(input)})
def destination = group(${SnippetFactory.literal(group)}).space(${SnippetFactory.literal(output)})
def batch = batch_${ns.tokenize('.').last()}
def orders = source.readAll(Template.of(SalesOrder).whereTag('batch', ai.badmonkey.agentspaces.api.space.Matchers.eq(batch)), 200)
def customers = source.readAll(Template.of(Customer).whereTag('batch', ai.badmonkey.agentspaces.api.space.Matchers.eq(batch)), 200)
def lease = Lease.of(Duration.ofMinutes(10))
"""
        String body
        switch(id){
            case 'data-objects':body="""println customers
println orders
println source.readAll(Template.of(Inventory).whereTag('batch', ai.badmonkey.agentspaces.api.space.Matchers.eq(batch)), 200)
assert customers.size() == 2 && orders.size() == 3
""";break
            case 'data-map':body="""def byId = customers.collectEntries { [(it.id()): it] }
orders.each { order ->
    def customer = byId[order.customerId()]
    destination.write(new EnrichedOrder(order.id(), customer.name(), customer.region(), order.amount()), lease, [batch: batch])
}
println 'Mapped ' + orders.size() + ' orders'
""";break
            case 'data-filter':body="""def eligible = orders.findAll { it.status() == 'OPEN' && it.amount() >= 100G }
eligible.each { order -> destination.write(new EligibleOrder(order.id(), order.customerId(), order.amount()), lease, [batch: batch]) }
println 'Eligible orders: ' + eligible*.id()
assert eligible*.id() == ['o1']
""";break
            case 'data-reduce':body="""orders.groupBy { it.customerId() }.each { customerId, rows ->
    BigDecimal total = rows.inject(0G) { sum, order -> sum + order.amount() }
    destination.write(new Revenue(customerId, rows.size(), total), lease, [batch: batch])
}
println 'Revenue summaries written'
""";break
            case 'data-report':body='''def escape = { value -> String.valueOf(value).replace('&','&amp;').replace('<','&lt;').replace('>','&gt;').replace('"','&quot;').replace("'",'&#39;') }
def byId = customers.collectEntries { [(it.id()): it.name()] }
def rows = orders.collect { order -> '<tr><td>' + escape(order.id()) + '</td><td>' + escape(byId[order.customerId()]) + '</td><td>' + escape(order.amount()) + '</td></tr>' }.join('\\n')
def total = orders.inject(0G) { sum, order -> sum + order.amount() }
def html = '<!doctype html><html><head><meta charset="utf-8"><title>Sales report</title><style>body{font:16px sans-serif;margin:3rem;color:#222}table{border-collapse:collapse}td,th{padding:.7rem;border:1px solid #ddd;text-align:left}</style></head><body><h1>Sales report</h1><p>Total: ' + escape(total) + '</p><table><thead><tr><th>Order</th><th>Customer</th><th>Amount</th></tr></thead><tbody>' + rows + '</tbody></table></body></html>'
destination.write(new Report(batch, 'text/html', html, orders.size()), lease, [batch: batch])
println html
''';break
        }
        String resultType=['data-map':'EnrichedOrder','data-filter':'EligibleOrder','data-reduce':'Revenue','data-report':'Report'][id]
        if(resultType)body+="\nprintln destination.readAll(Template.of(${resultType}).whereTag('batch', ai.badmonkey.agentspaces.api.space.Matchers.eq(batch)), 200)\n"
        String instructions="## ${entry.title}\n${entry.summary}\n\nInput: **${group}/${input}**. Output: **${group}/${output}**. Both spaces must already exist in the peer configuration. Run Types, Seed sample data, then Transform/report. Seed writes real objects; reads do not consume them. Reads are bounded to 200 per type and select this insertion's current batch tag. Every output has a ten-minute lease. Rerunning a transform writes additional entries: this is a batch example, not an exactly-once ETL job. Use the running reduction feature for continuous aggregation.\n\nThe batch id is kept in the binding for later cells. Reseeding creates a fresh batch. HTML report content escapes source values and is stored as a Report record; it does not write a file or open a browser. Select its local type in Space tools to inspect it."
        [WorkspaceStore.block('markdown',entry.title,instructions),cell(entry.title+' · Types','package '+ns+'\n'+types,'setup'),cell(entry.title+' · Seed sample data',setup),cell(entry.title+' · Transform / inspect',prefix+body)]
    }
    static Map cell(String title,String source,String role='action'){def b=WorkspaceStore.block('code',title,source);b.role=role;b}
}
