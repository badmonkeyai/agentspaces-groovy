/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.codehaus.groovy.ast.ClassHelper
import org.codehaus.groovy.ast.ClassNode
import org.codehaus.groovy.classgen.GeneratorContext
import org.codehaus.groovy.control.*
import org.codehaus.groovy.control.customizers.CompilationCustomizer

/** Imports from successfully executed cells belong to this notebook generation. */
class NotebookImports extends CompilationCustomizer {
    final Map<String,Map> cells=[:]
    long revision=0
    String block,file
    Map pending
    NotebookImports(){super(CompilePhase.CONVERSION)}
    void begin(String block,String file){this.block=block;this.file=file;pending=null}
    void commit(){if(pending!=null&&cells[block]!=pending){cells[block]=pending;revision++}}
    @Override void call(SourceUnit source,GeneratorContext context,ClassNode type){
        if(file==null||!source.name.endsWith(file)||pending!=null)return
        def module=source.AST
        pending=[imports:module.imports.collect{[alias:it.alias,type:it.type.name]},
                 stars:module.starImports.collect{it.packageName},
                 statics:module.staticImports.collect{k,v->[alias:k,type:v.type.name,field:v.fieldName]},
                 staticStars:module.staticStarImports.collect{k,v->[alias:k,type:v.type.name]}]
        // A cell's own imports take precedence; later setup cells replace earlier aliases.
        Map aliases=[:],statics=[:],staticStars=[:];Set stars=new LinkedHashSet()
        cells.findAll{k,v->k!=block}.values().each{saved->
            saved.imports.each{aliases[it.alias]=it.type};stars.addAll(saved.stars)
            saved.statics.each{statics[it.alias]=it};saved.staticStars.each{staticStars[it.alias]=it.type}
        }
        aliases.each{alias,name->if(!module.imports.any{it.alias==alias})module.addImport(alias,ClassHelper.make(name))}
        stars.each{pkg->
            // Groovy source supports Outer.* member-type imports, while programmatic
            // package-star imports do not resolve those member types automatically.
            Class owner=null
            try{owner=Class.forName(pkg.substring(0,pkg.length()-1),false,source.classLoader)}catch(ClassNotFoundException ignored){}
            if(owner!=null){
                owner.getClasses().each{member->if(!module.imports.any{it.alias==member.simpleName})module.addImport(member.simpleName,ClassHelper.make(member))}
            }else if(!module.starImports.any{it.packageName==pkg})module.addStarImport(pkg)
        }
        statics.each{alias,value->if(!module.staticImports.containsKey(alias))module.addStaticImport(ClassHelper.make(value.type),value.field,alias)}
        staticStars.each{alias,name->if(!module.staticStarImports.containsKey(alias))module.addStaticStarImport(alias,ClassHelper.make(name))}
    }
}
