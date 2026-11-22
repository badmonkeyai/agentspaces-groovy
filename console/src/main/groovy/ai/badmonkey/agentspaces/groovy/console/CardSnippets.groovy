/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

/** Generates source from identifiers, never evaluates advertised code or loads remote classes. */
class CardSnippets {
    static Map build(Map row,String language='groovy') {
        if(!(row.kind in ['asset','model','agent','app']))throw new IllegalArgumentException('Select an advertised card')
        boolean clj=language=='clojure'
        String cardType=row.kind.capitalize()+'Card'
        Closure quote=clj?{Object s->WorkspaceStore.JSON.writeValueAsString(s.toString())}:{Object s->SnippetFactory.literal(s.toString())}
        String g=quote(row.group),id=quote(row.id),issuer=quote(row.issuer)
        Map contract=row.card?:[:]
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
}
