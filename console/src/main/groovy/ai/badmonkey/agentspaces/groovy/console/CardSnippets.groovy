/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

/** Generates source from identifiers, never evaluates advertised code or loads remote classes. */
class CardSnippets {
    static Map build(Map row,String language='groovy') {
        if(row.card!=null&&!(row.card instanceof Map))throw new IllegalArgumentException('Card snapshot unavailable; refresh Fleet or load full details first')
        if(!(row.kind in ['asset','model','agent','app']))throw new IllegalArgumentException('Select an advertised card')
        if(row.kind=='asset'&&(ai.badmonkey.agentspaces.cards.AssetCalls.readable(row.card?.access?:[:])||ai.badmonkey.agentspaces.cards.AssetCalls.invocable(row.card?.access?:[:])))return standard(row,language)
        boolean clj=language=='clojure'
        String cardType=row.kind.capitalize()+'Card'
        Closure quote=clj?{Object s->WorkspaceStore.JSON.writeValueAsString(s.toString())}:{Object s->SnippetFactory.literal(s.toString())}
        String g=quote(row.group),id=quote(row.id),issuer=quote(row.issuer)
        Map contract=row.card?:[:]
        if(row.selectedAction||row.selectedThread||row.kind=='app')return interaction(row,language)
        Map route=(row.kind=='asset'?contract.access:row.kind=='model'?contract.limits:null) as Map
        boolean typed=route?.space&&route.requestType&&route.responseType
        boolean dataset=typed&&route.requestType=='ai.badmonkey.agentspaces.groovy.console.publication.PublicationProtocol$DatasetQuery'&&route.responseType=='ai.badmonkey.agentspaces.groovy.console.publication.PublicationProtocol$DatasetReply'
        String source
        if(clj){
            source=""";; Resolve this card from live discovery; an expired/missing provider returns not-ready.
(import '(ai.badmonkey.agentspaces.api.ad $cardType))
(import '(java.util.function Predicate))
(let [cards (.find (.discovery (aspace-group $g)) $cardType
                   (reify Predicate
                     (test [_ ad] (and (= $id (.id ad))
                                       (= $issuer (.value (.issuer ad)))))))
      card (first cards)]
  (if-not card
    {:status "not-ready" :next "Join the group, wait for discovery, then rerun."}
"""
            if(typed){
                String req=dataset?'(ai.badmonkey.agentspaces.groovy.console.publication.PublicationProtocol$DatasetQuery. (str (java.util.UUID/randomUUID)) (.asset card))':'nil'
                String resp=dataset?'ai.badmonkey.agentspaces.groovy.console.publication.PublicationProtocol$DatasetReply':'nil'
                source+="""    ;; Register the declared wire records locally before sending. Custom contracts
    ;; must support the console requestId correlation protocol; review the card.
    (let [contract (${row.kind=='asset'?'.access':'.limits'} card)
          request $req ; TODO: construct the declared request with your inputs
          response-type $resp] ; TODO: supply the locally registered response class
      (if (and request response-type)
        (.request console $g card request response-type (java.time.Duration/ofSeconds 10))
        {:status "configure-request" :contract contract}))))
"""
            }else source+="""    ;; Review this contract and implement its declared interaction explicitly.
    ;; Agent actions may consume/take tasks; AppCard metadata describes its UI.
    card))
"""
        }else{
            source="""// Resolve this card from live discovery; insertion never invokes a service.
import ai.badmonkey.agentspaces.api.ad.$cardType

def card = group($g).discovery().find($cardType, { ad ->
    ad.id() == $id && ad.issuer().value() == $issuer
} as java.util.function.Predicate).find()
if (!card) return [status:'not-ready', next:'Join the group, wait for discovery, then rerun.']

"""
            if(typed){
                String req=dataset?'new ai.badmonkey.agentspaces.groovy.console.publication.PublicationProtocol.DatasetQuery(UUID.randomUUID().toString(), card.asset())':'null'
                String resp=dataset?'ai.badmonkey.agentspaces.groovy.console.publication.PublicationProtocol.DatasetReply':'null'
                source+="""// Register the declared wire records locally before sending. Custom contracts
// must support the console requestId correlation protocol; review the card.
def contract = card.${row.kind=='asset'?'access':'limits'}()
def request = $req // TODO: construct the declared request with your inputs
Class responseType = $resp // TODO: locally registered response class
if (request == null || responseType == null) return [status:'configure-request', contract:contract]
console.request($g, card, request, responseType, java.time.Duration.ofSeconds(10))
"""
            }else source+="""// Review the contract before implementing its interaction. No generic invocation
// is assumed: agents declare actions; applications declare their UI contract.
card
"""
        }
        Map block=WorkspaceStore.block('code','Use '+cardType+': '+row.title,source)
        block.language=clj?'clojure':'groovy';block
    }
    static Map interaction(Map row,String language){
        boolean clj=language=='clojure'
        Map plain=new LinkedHashMap(row);plain.remove('selectedAction');plain.remove('selectedThread')
        // Reuse live id/issuer discovery without recursively generating the interaction.
        plain.kind=row.kind=='app'?'agent':row.kind
        Map base=build(plain,language)
        if(row.kind=='app')base.source=base.source.replace('AgentCard','AppCard')
        String marker=clj?'    ;; Review this contract':'// Review the contract'
        String prefix=base.source.substring(0,base.source.indexOf(marker))
        Closure q={Object value->clj?WorkspaceStore.JSON.writeValueAsString(value.toString()):SnippetFactory.literal(value.toString())}
        String body
        if(row.kind=='app')body=clj?"""    ;; Inspect the live host; open via the Fleet context menu. Sign-on stays with the app host.
    {:url (or (some-> (.host card) (.url)) (.url card)) :ui (.ui card) :kind (.kind card)}))
""":"""// Inspect the live host; open via the Fleet context menu. Sign-on stays with the app host.
[url: card.host()?.url() ?: card.url(), ui: card.ui(), kind: card.kind()]
"""
        else if(row.selectedThread){
            Map t=row.selectedThread
            body=clj?"""    ;; This is a conversation, not a correlated request/reply. Use its local ChatMessage schema.
    {:space ${q(t.space)} :key ${q(t.key?:'')} :scope ${q(t.scope)}}))
""":"""// This is a conversation, not a correlated request/reply. Use its local ChatMessage schema.
[space:${q(t.space)}, key:${q(t.key?:'')}, scope:${q(t.scope)}]
"""
        }else body=clj?"""    ;; Construct a locally defined request and supply its locally defined response class.
    ;; Nothing is sent until both TODO values are filled. Thread-watching notify actions use chat instead.
    (let [request nil response-type nil]
      (if (and request response-type)
        (.invokeAgentAction console ${q(row.group)} card ${q(row.selectedAction)} request response-type (java.time.Duration/ofSeconds 5))
        {:status "configure-request" :actions (.actions card)}))))
""":"""// Construct a locally defined request and supply its locally defined response class.
// Nothing is sent until both TODO values are filled. Thread-watching notify actions use chat instead.
def request = null
Class responseType = null
if (request == null || responseType == null) return [status:'configure-request', actions:card.actions()]
console.invokeAgentAction(${q(row.group)}, card, ${q(row.selectedAction)}, request, responseType, java.time.Duration.ofSeconds(5))
"""
        base.source=prefix+body;base.title='Use '+row.kind.capitalize()+'Card: '+row.title;base
    }

    static Map standard(Map row,String language){
        Map plain=new LinkedHashMap(row);plain.card=[:]
        Map block=build(plain,language)
        Map route=row.card.access
        boolean query=ai.badmonkey.agentspaces.cards.AssetCalls.readable(route)&&!row.selectedOperation
        boolean clj=language=='clojure'
        Closure quote=clj?{value->WorkspaceStore.JSON.writeValueAsString(value.toString())}:{value->SnippetFactory.literal(value.toString())}
        String lane=quote(route.space?:'data')
        String operation=quote(row.selectedOperation?:ai.badmonkey.agentspaces.cards.AssetCalls.operations(route).find()?:'predict')
        List parameters=(route.parameters?:'').split(',').findAll{it}.collect{it.trim()}
        String queryArgs=clj?'{'+parameters.collect{quote(it)+' '+quote('TODO')}.join(' ')+'}':parameters?'['+parameters.collect{quote(it)+': '+quote('TODO')}.join(', ')+']':'[:]'
        String queryHelp=parameters?'Fill query parameters; required: '+(route.required?:'none'):'This snapshot accepts no parameters'
        if(clj){
            String prefix=block.source.substring(0,block.source.indexOf('    ;; Review this contract'))
            block.source=prefix+(query?"""    ;; $queryHelp. Decode numeric column strings explicitly.
    (.fetch (ai.badmonkey.agentspaces.connect.DataQueryClient.
              (.space (aspace-group ${quote(row.group)}) $lane) "notebook-client"
              (java.util.HashSet. [(.issuer card)]))
            (.asset card) $queryArgs (java.time.Duration/ofSeconds 3))))
""":"""    ;; Fill the declared input-schema parameters before invoking.
    (.get (ai.badmonkey.agentspaces.connect.AssetInvocations/invoke
            (.space (aspace-group ${quote(row.group)}) $lane) card $operation
            (ai.badmonkey.agentspaces.cards.AssetCalls/encode card {} nil) (java.time.Duration/ofSeconds 3)))))
""")
        }else{
            String prefix=block.source.substring(0,block.source.indexOf('// Review the contract'))
            block.source=prefix+(query?"""// Standard query client pins the provider issuer and reuses live results.
// $queryHelp. Decode numeric column strings explicitly.
def client = new ai.badmonkey.agentspaces.connect.DataQueryClient(
    group(${quote(row.group)}).space($lane), 'notebook-client', Set.of(card.issuer()))
client.fetch(card.asset(), $queryArgs, java.time.Duration.ofSeconds(3))
""":"""// Fill the declared input-schema parameters before invoking.
ai.badmonkey.agentspaces.connect.AssetInvocations.invoke(
    group(${quote(row.group)}).space($lane), card, $operation,
    ai.badmonkey.agentspaces.cards.AssetCalls.encode(card, [:], null), java.time.Duration.ofSeconds(3)).get()
""")
        }
        block
    }

}
