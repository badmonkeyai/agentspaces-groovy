/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import java.util.concurrent.TimeUnit
import static org.assertj.core.api.Assertions.*

@EnabledIfSystemProperty(named='console.network',matches='true')
class PublicConnectTest {
    @Test @Timeout(90L) void publicThirdPartyRestAndOauthRecipesWorkWithoutPrivateCredentials(){
        def session=new IsolatedSession()
        try{
            ['connect-rest','connect-oidc','connect-oauth'].each{id->session.runNotebook(ConnectRecipes.build(id,null,null)).get(35,TimeUnit.SECONDS)}
            assertThat(session.lastResult).isNotNull()
        }finally{session.close()}
    }
}
