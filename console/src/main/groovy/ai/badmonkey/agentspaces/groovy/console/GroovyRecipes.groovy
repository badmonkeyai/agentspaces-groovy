/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

class GroovyRecipes {
    static final List<Map> ENTRIES=[
        [id:'groovy-collections',title:'Collections / map, filter, reduce',summary:'Pure Groovy collect, findAll, groupBy, and inject over a small list. No peer required.'],
        [id:'groovy-closures',title:'Closures / compose transformations',summary:'Build reusable validation and transformation closures. No peer required.'],
        [id:'groovy-csv',title:'CSV / generate escaped text',summary:'Use Groovy collections and strings to create CSV with quoted cells. No files are written.'],
        [id:'groovy-dates',title:'Dates / validate and summarize',summary:'Parse ISO dates, reject invalid input, and summarize by month. No peer required.']
    ].asImmutable()
    static List<Map> build(String id){
        Map entry=ENTRIES.find{it.id==id};if(entry==null)throw new IllegalArgumentException('Unknown Groovy recipe')
        Map<String,String> sources=[
            'groovy-collections':'''def rows = [[team:'sales', value:3], [team:'ops', value:7], [team:'sales', value:5]]
def mapped = rows.collect { it + [doubled: it.value * 2] }
def filtered = mapped.findAll { it.value >= 5 }
def totals = rows.groupBy { it.team }.collectEntries { team, items -> [(team): items.inject(0) { sum, item -> sum + item.value }] }
assert totals == [sales:8, ops:7]
println([mapped:mapped, filtered:filtered, totals:totals])
''',
            'groovy-closures':'''def valid = { row -> row.name?.trim() && row.amount instanceof Number && row.amount >= 0 }
def normalize = { row -> [name:row.name.trim().toUpperCase(Locale.ROOT), amount:row.amount] }
def rows = [[name:' Mina ', amount:12], [name:'', amount:-1]]
def result = rows.findAll(valid).collect(normalize)
assert result == [[name:'MINA', amount:12]]
println result
''',
            'groovy-csv':'''def escape = { value -> '"' + String.valueOf(value).replace('"', '""') + '"' }
def rows = [['customer','amount'], ['Mina, Inc',120], ['Omar "Ops"',80]]
def csv = rows.collect { row -> row.collect(escape).join(',') }.join(System.lineSeparator())
assert csv.contains('"Mina, Inc"') && csv.contains('"Omar ""Ops"""')
println csv
''',
            'groovy-dates':'''import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeParseException

def accepted = []; def rejected = []
['2026-01-03','2026-01-20','2026-02-02','invalid'].each { text ->
    try { accepted << LocalDate.parse(text) } catch (DateTimeParseException ignored) { rejected << text }
}
def byMonth = accepted.groupBy { YearMonth.from(it).toString() }.collectEntries { month, dates -> [(month):dates.size()] }
assert byMonth == ['2026-01':2, '2026-02':1]
println([counts:byMonth, rejected:rejected])
''']
        [WorkspaceStore.block('markdown',entry.title,'## '+entry.title+'\n'+entry.summary+'\n\nThis cell operates only on its sample values. Copy the transformations into a Data Recipe to apply them to space objects.'),DataRecipes.cell(entry.title,sources[id])]
    }
}
