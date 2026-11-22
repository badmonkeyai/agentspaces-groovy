/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import javax.swing.*
import javax.swing.tree.*
import static org.assertj.core.api.Assertions.*
class ResultObjectTreeTest {
    @Test void navigatesNestedCollectionsRecordsNullAndCycleMarkers(){
        SwingUtilities.invokeAndWait{
            def shipment=new ai.badmonkey.agentspaces.groovy.console.readiness.ReadinessProtocol.Shipment('S1',0.5d,400d,8d,1)
            Map cycle=[:];cycle.self=cycle
            def browser=new ResultObjectTree()
            browser.setSnapshot(SnapshotValues.freeze([shipments:[shipment],missing:null,cycle:cycle]))
            def root=browser.tree.model.root
            assertThat(root.childCount).isEqualTo(3)
            def shipments=root.getChildAt(0)
            browser.tree.expandPath(new TreePath(shipments.path))
            assertThat(shipments.childCount).isEqualTo(1)
            assertThat(browser.tree.isExpanded(new TreePath(shipments.path))).isTrue()
            def row=shipments.firstChild
            browser.tree.expandPath(new TreePath(row.path))
            assertThat(browser.tree.isExpanded(new TreePath(row.path))).isTrue()
            assertThat(row.children().toList()*.toString()).anyMatch{it.contains('id = S1')}
            assertThat(root.getChildAt(1).toString()).contains('null')
            def cyclic=root.getChildAt(2);browser.expand(cyclic)
            assertThat(cyclic.firstChild.toString()).contains('cyclic reference')
            browser.tree.selectionPath=new TreePath(row.firstChild.path)
            assertThat(browser.details.text).isNotBlank()
        }
    }
}
