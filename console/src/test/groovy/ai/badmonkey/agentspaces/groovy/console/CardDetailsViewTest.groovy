/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import javax.swing.*
import javax.swing.tree.TreePath
import static org.assertj.core.api.Assertions.*
class CardDetailsViewTest {
    @Test void appOpeningUsesItsLiveHostAndRefusesStoppedOrNonWebRoutes(){
        assertThat(WorkspaceWindow.appUri([kind:'app',card:[url:'http://fallback.test',host:[url:'https://host.test/app',status:'serving']]]).toString()).isEqualTo('https://host.test/app')
        assertThatThrownBy{WorkspaceWindow.appUri([kind:'app',card:[url:'file:///tmp/report']])}.isInstanceOf(IllegalArgumentException)
        assertThatThrownBy{WorkspaceWindow.appUri([kind:'app',card:[url:'https://host.test',host:[status:'stopped']]])}.isInstanceOf(IllegalStateException)
    }

    @Test void allFourCardsExposeEveryAppendixBFieldAndNestedDetails(){
        SwingUtilities.invokeAndWait{
            def view=new CardDetailsView(new JTextArea())
            CardDetailsView.TYPES.each{kind,type->
                Map row=[kind:kind,title:'Example',card:[id:'card-id',issuer:[value:'peer'],group:[value:'group'],
                    actions:[[name:'classify',contract:[pre:['ready'],post:['classified'],cost:'small',methods:['direct']]]],
                    ui:[components:[[id:'main',controls:['classify']]]],origin:[system:'notebook',attrs:['notebook.source':'sample']],
                    provenance:[weightHash:'sha256:weights'],access:[parameters:'sku']]]
                view.showCard(row)
                def root=view.properties.tree.model.root
                assertThat(root.children().toList().take(type.recordComponents.length)*.name).containsExactly(*type.recordComponents*.name)
                assertThat(CardDetailsView.fields(row).ttl).isEqualTo('Not declared')
                def child=root.children().toList().find{it.name=='issuer'}
                view.properties.expand(child)
                assertThat(child.getChildAt(0).value).isEqualTo('peer')
                def path=new TreePath(child.path);view.properties.tree.expandPath(path)
                view.showCard(row)
                assertThat(view.properties.tree.isExpanded(new TreePath(view.properties.tree.model.root.children().toList().find{it.name=='issuer'}.path))).isTrue()
            }
            def fields=CardDetailsView.fields([kind:'agent',card:[spill:[root:'swarm-root',size:123,parts:['actions','ui']]]])
            assertThat(fields.actions).isEqualTo('Stored in spill document: swarm-root')
            assertThat(fields.spill.size).isEqualTo(123)
            boolean requested=false;view.resolve={requested=true}
            view.showCard([kind:'agent',title:'Spilled',card:[spill:[root:'swarm-root',size:123,parts:['actions']]]])
            assertThat(view.load.enabled).isTrue();view.load.doClick();assertThat(requested).isTrue()
            view.showCard([kind:'model',title:'Limited snapshot',card:'[snapshot value budget exhausted]'])
            assertThat(view.notice.text).contains('capture limit')
            assertThat(CardDetailsView.fields([kind:'model',card:'[budget]']).snapshotStatus).isEqualTo('[budget]')
        }
    }
}
