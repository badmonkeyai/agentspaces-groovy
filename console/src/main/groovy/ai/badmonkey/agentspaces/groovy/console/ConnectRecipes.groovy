/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

class ConnectRecipes {
    static final List<Map> ENTRIES=[
        [id:'connect-rest',title:'REST / read JSON',summary:'GET a sample post from JSONPlaceholder using bounded HTTPS and JSON parsing.'],
        [id:'connect-post',title:'REST / POST JSON',summary:'POST sample JSON to JSONPlaceholder. Its demo writes are simulated, not persisted.'],
        [id:'connect-space',title:'REST / import into a space',summary:'Read a REST object and store a typed copy with a lease in the selected space.'],
        [id:'connect-oidc',title:'OIDC / discover an issuer',summary:'Read and validate issuer metadata from Duende’s public IdentityServer demo.'],
        [id:'connect-oauth',title:'OAuth2 / authenticated REST',summary:'Use OIDC discovery and client credentials to call Duende’s bearer-protected demo API. Tokens stay inside the helper.']
    ].asImmutable()
    static List<Map> build(String id,String group,String space){
        Map entry=ENTRIES.find{it.id==id};if(!entry)throw new IllegalArgumentException('Unknown Connect recipe')
        String source='import ai.badmonkey.agentspaces.groovy.console.NotebookHttp\n'
        String rest="def base = System.getenv('AGCONSOLE_REST_BASE') ?: 'https://jsonplaceholder.typicode.com'\ndef local = System.getenv('AGCONSOLE_HTTP_LOOPBACK') == 'true'\n"
        String oidc="def issuer = System.getenv('AGCONSOLE_OIDC_ISSUER') ?: 'https://demo.duendesoftware.com'\ndef local = System.getenv('AGCONSOLE_HTTP_LOOPBACK') == 'true'\n"
        List<Map> blocks=[]
        switch(id){
            case 'connect-rest':source+=rest+"def post = NotebookHttp.json(base + '/posts/1', 'GET', null, local)\nassert post.id == 1\nprintln post\npost\n";break
            case 'connect-post':source+=rest+"def created = NotebookHttp.json(base + '/posts', 'POST', [title:'Notebook sample',body:'Hello from Groovy',userId:1], local)\nprintln created\ncreated\n";break
            case 'connect-oidc':source+=oidc+"def metadata = NotebookHttp.discovery(issuer, local)\nprintln metadata.findAll { key, value -> key in ['issuer','token_endpoint','authorization_endpoint','jwks_uri'] }\nmetadata.issuer\n";break
            case 'connect-oauth':source+=oidc+'''// These defaults are deliberately public DEMO credentials, not production secrets.
// Use environment variables for your own client, and do not print tokens or secrets.
def clientId = System.getenv('AGCONSOLE_OAUTH_CLIENT_ID') ?: 'm2m'
def clientSecret = System.getenv('AGCONSOLE_OAUTH_CLIENT_SECRET') ?: 'secret'
def scope = System.getenv('AGCONSOLE_OAUTH_SCOPE') ?: 'api'
def resource = System.getenv('AGCONSOLE_OAUTH_RESOURCE') ?: issuer + '/api/test'
def result = NotebookHttp.oauthGet(issuer, clientId, clientSecret, scope, resource, local)
println result
result
''';break
            case 'connect-space':
                if(!group||!space)throw new IllegalArgumentException('Select a configured group and space for the REST import')
                String ns='restrecipes.r'+UUID.randomUUID().toString().replace('-','')
                blocks<<DataRecipes.cell('REST import · Types','package '+ns+'\nrecord WebPost(int id, String title, String body) {}\n','setup')
                source+='import '+ns+'.WebPost\n'+rest+"def post = NotebookHttp.json(base + '/posts/1', 'GET', null, local)\ngroup(${SnippetFactory.literal(group)}).space(${SnippetFactory.literal(space)}).write(new WebPost(post.id as int, post.title as String, post.body as String), ai.badmonkey.agentspaces.api.space.Lease.of(java.time.Duration.ofMinutes(10)))\nprintln 'Imported post ' + post.id\n";break
        }
        String notes='## '+entry.title+'\n'+entry.summary+'\n\nInserting does not make a network request. Run explicitly to contact the third-party demo. HTTPS, finite timeouts, JSON responses, a 1 MiB body cap, and no redirects are used. The normal build uses loopback fixtures; the public network check is opt-in. Override endpoints/credentials through AGCONSOLE_* environment variables before starting the console. HTTP is allowed only for explicit loopback fixtures.\n\nOAuth client credentials is machine-to-machine authorization, using OIDC discovery; it is not interactive user login and does not validate or return an ID token. Tokens are not returned, printed, or saved to notebook bindings by the helper. The selected API response can contain application data, which appears in output/export.'
        [WorkspaceStore.block('markdown',entry.title,notes)]+blocks+[DataRecipes.cell(entry.title,source)]
    }
}
