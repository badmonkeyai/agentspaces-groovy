/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import ai.badmonkey.agentspaces.api.space.Template
import ai.badmonkey.agentspaces.api.spi.SchemaRegistry
import ai.badmonkey.agentspaces.harness.records.*

/**
 * The coding-agent harness's records in the console (agentspaces-harness.md D4, D13). The peer names them
 * {@code aspace:harness/Name@1} through {@link HarnessSchemas}, as the Rust resident and the personal workspace
 * do, and every other type {@code <class name>#v1} as before. The PWS's space advertisements carry no useful
 * schema hints for the harness spaces (it reads them as plain objects), so the spaces map to the records they
 * carry by name: the six default {@code harness-*} spaces, and a created {@code team-*} space by the kinds its
 * {@code SpaceInfo} in {@code harness-spaces} states (tasks and notes when it states none).
 */
class HarnessTypes {
    static final String TASKS='harness-tasks', NOTES='harness-notes', SPACES='harness-spaces'
    /** The tag a Task carries for its claim (a take on it), as the resident writes it. */
    static final String TASK_KEY='task.key'
    /** The tag a Result carries: the agent that published the task, so the publisher's inbox finds it. */
    static final String PUBLISHER='task.publisher'
    static final Map<String,List<Class>> BY_SPACE=[
        (TASKS):[Task,Progress,Result],(NOTES):[Note],(SPACES):[SpaceInfo],
        'harness-reservations':[Reservation],'harness-presence':[Presence],'harness-live':[Activity]
    ].asImmutable()
    static final Map<String,List<Class>> BY_KIND=[tasks:[Task,Progress,Result],notes:[Note]].asImmutable()
    private static final HarnessSchemas NAMES=new HarnessSchemas()

    /** The harness records, Note first (HarnessSchemas.RECORDS). */
    static List<Class> records(){HarnessSchemas.RECORDS as List<Class>}

    /** The registry a console peer names its types with: harness records by their harness names, others as before. */
    static SchemaRegistry registry(){new HarnessSchemas()}

    static boolean team(String space){space!=null&&SpaceInfo.NAME.matcher(space).matches()}

    static boolean harnessSpace(String space){BY_SPACE.containsKey(space)||team(space)}

    /** The record class names a space carries: by its name, a team space by its kinds. */
    static List<String> typesFor(String space,List<String> kinds=null){
        List<Class> out=BY_SPACE[space]
        if(out==null&&team(space)){
            out=(kinds?:['tasks','notes']).collectMany{BY_KIND[it as String]?:[]}
            if(!out)out=BY_KIND.tasks+BY_KIND.notes
        }
        (out?:[]).collect{it.name}.unique()
    }

    /** The local class name an advertised schema name stands for: a harness record's, else {@code <class>#v1}'s; null when neither. */
    static String localName(String schema){
        if(!schema)return null
        Class type=NAMES.classFor(schema).orElse(null)
        if(type!=null)return type.name
        schema.endsWith('#v1')&&schema.length()>3?schema.substring(0,schema.length()-3):null
    }

    /**
     * What each created space is for, by name, from the group's {@code harness-spaces} (the first description of a
     * name wins, as the resident's space_list shows it); empty when this peer has no {@code harness-spaces}.
     */
    static Map<String,Map> infos(def group,int limit=200){
        Map<String,Map> out=[:]
        if(!(SPACES in group.spaceNames()))return out
        try{
            List entries=group.space(SPACES).readAllEntries(Template.of(SpaceInfo),limit).toList()
            entries.sort{a,b->a.issued()<=>b.issued()}.each{entry->
                SpaceInfo info=entry.value() as SpaceInfo
                if(!out.containsKey(info.name()))out[info.name()]=[purpose:info.purpose(),createdBy:entry.issuer()?.toString(),repo:info.repo(),kinds:info.kinds()]
            }
        }catch(RuntimeException ignored){
            // a group still settling: the spaces are listed without their purposes
        }
        out
    }
}
