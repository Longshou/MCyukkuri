import com.sun.source.tree.*;
import com.sun.source.util.*;
import java.nio.file.*;
import java.util.*;
import javax.tools.*;

/** Parse Java syntax without loading Minecraft: trace string values reaching face setters. */
class FaceUsage {
    record Method(MethodTree tree, String file, List<String> classes, Map<String,List<ExpressionTree>> values, Map<String,Boolean> types) {}
    record Call(MethodInvocationTree tree, Method owner) {}
    static final List<Method> methods = new ArrayList<>();
    static final List<Call> calls = new ArrayList<>();
    static final Map<String,List<Method>> classMethods = new HashMap<>();
    static final Map<String,List<ExpressionTree>> fields = new HashMap<>();
    static final Map<String,Boolean> fieldTypes = new HashMap<>();
    /** Record name -> its component names; what their constructors are given is kept under the component's name in recordValues. */
    static final Map<String,List<String>> records = new HashMap<>();
    static final Map<String,List<Construction>> recordValues = new HashMap<>();
    /** Field name -> the values methods set it to, each with the method to resolve it in. */
    static final Map<String,List<Assigned>> assigned = new HashMap<>();
    record Assigned(ExpressionTree value, Method owner) {}
    record Construction(NewClassTree tree, Method owner, int argument) {}
    static final Map<String,Set<String>> emitted = new TreeMap<>();
    static String name(MethodInvocationTree call) {
        var select = call.getMethodSelect();
        return select instanceof MemberSelectTree m ? m.getIdentifier().toString() : select.toString();
    }
    static void bind(Map<String,List<ExpressionTree>> values,String key,ExpressionTree value) {
        if(value!=null) values.computeIfAbsent(key,k->new ArrayList<>()).add(value);
    }
    /** Overloads share a name and arity: a literal argument of the other kind rules a call out of this overload. */
    /** Whether an argument is a String, or null when its declaration is out of sight. */
    static Boolean text(ExpressionTree tree,Method owner) {
        if(tree instanceof LiteralTree literal) return literal.getValue()==null ? null : literal.getValue() instanceof String;
        if(tree instanceof ParenthesizedTree p) return text(p.getExpression(),owner);
        if(tree instanceof ConditionalExpressionTree c) {
            var first=text(c.getTrueExpression(),owner);
            return first!=null ? first : text(c.getFalseExpression(),owner);
        }
        if(tree instanceof IdentifierTree id) return owner.types.getOrDefault(id.getName().toString(),fieldTypes.get(id.getName().toString()));
        if(tree instanceof MemberSelectTree m) return m.getExpression().toString().equals("YukkuriAction") ? Boolean.FALSE : fieldTypes.get(m.getIdentifier().toString());
        // A call's type is its declared return type when every same-named method agrees (e.g. y.panicFace() is a String).
        if(tree instanceof MethodInvocationTree invocation) {
            Boolean type=null;
            for(var method:methods) if(method.tree.getName().contentEquals(name(invocation)) && method.tree.getReturnType()!=null) {
                boolean string=method.tree.getReturnType().toString().equals("String");
                if(type!=null && type!=string) return null;
                type=string;
            }
            return type;
        }
        return null;
    }
    static boolean fits(Call call,List<? extends VariableTree> params) {
        for(int i=0;i<params.size();i++) {
            Boolean text=text(call.tree.getArguments().get(i),call.owner);
            if(text!=null && text!=params.get(i).getType().toString().equals("String")) return false;
        }
        return true;
    }
    /** The face is the first String parameter of the overload a call fits; the action overloads take the clip first. */
    static Set<Integer> faceArguments(Call call) {
        var result=new TreeSet<Integer>();
        boolean declared=false;
        for(var method:methods) {
            var params=method.tree.getParameters();
            if(!method.tree.getName().contentEquals(name(call.tree)) || params.size()!=call.tree.getArguments().size() || !fits(call,params)) continue;
            declared=true;
            for(int i=0;i<params.size();i++) if(params.get(i).getType().toString().equals("String")) { result.add(i);break; }
        }
        if(!declared) result.add(0);
        return result;
    }
    static boolean declares(String owner,Call call) {
        int arity=call.tree.getArguments().size();
        for(var candidate:classMethods.getOrDefault(owner,List.of())) {
            if(!candidate.tree.getName().contentEquals(name(call.tree))) continue;
            var params=candidate.tree.getParameters();
            if(!params.isEmpty() && params.getLast().toString().contains("...")) {
                int fixed=params.size()-1;
                if(arity>=fixed && fits(call,params.subList(0,fixed))) return true;
            } else if(arity==params.size() && fits(call,params)) return true;
        }
        return false;
    }
    /** Limit a call to an apparent declaration. Keep uncertain receivers, inherited calls and static imports in the scan. */
    static boolean targets(Call call,Method method) {
        var select=call.tree.getMethodSelect();
        String owner=method.classes.getLast();
        if(select instanceof IdentifierTree) return call.owner.classes.contains(owner)
                || call.owner.classes.stream().noneMatch(c->declares(c,call));
        if(select instanceof MemberSelectTree m) {
            String expression=m.getExpression().toString();
            String simple=expression.substring(expression.lastIndexOf('.')+1);
            return owner.equals(simple) || !declares(simple,call);
        }
        return true;
    }
    /** One expression in the method it is read in, the strings it holds itself and the expressions its value may come from. */
    static final class Source {
        final Set<String> own=new TreeSet<>();
        final List<Source> from=new ArrayList<>();
    }
    static final Map<Method,Map<Tree,Source>> sources=new IdentityHashMap<>();
    static final Map<String,List<Call>> callsTo=new HashMap<>();
    static final Map<String,List<Method>> methodsOf=new HashMap<>();
    static String key(String name,int arity) { return name+"/"+arity; }

    /** Every string that may reach this expression. */
    static Set<String> values(Tree tree,Method owner) {
        var result=new TreeSet<String>();
        if(tree==null) return result;
        var seen=Collections.<Source>newSetFromMap(new IdentityHashMap<>());
        var open=new ArrayDeque<Source>(List.of(source(tree,owner)));
        while(!open.isEmpty()) {
            var next=open.pop();
            if(!seen.add(next)) continue;
            result.addAll(next.own);
            open.addAll(next.from);
        }
        return result;
    }
    /** Built once for each expression, so that a field or a method many faces pass through is not searched again for every one of them. */
    static Source source(Tree tree,Method owner) {
        var known=sources.computeIfAbsent(owner,k->new IdentityHashMap<>());
        var made=known.get(tree);
        if(made!=null) return made;
        var one=new Source();
        known.put(tree,one);
        java.util.function.BiConsumer<Tree,Method> from=(t,o)->{ if(t!=null) one.from.add(source(t,o)); };
        if(tree instanceof LiteralTree literal && literal.getValue() instanceof String s) {
            if(!s.isEmpty()) one.own.add(s);
        } else if(tree instanceof ParenthesizedTree p) from.accept(p.getExpression(),owner);
        else if(tree instanceof ConditionalExpressionTree c) {
            from.accept(c.getTrueExpression(),owner);
            from.accept(c.getFalseExpression(),owner);
        } else if(tree instanceof SwitchExpressionTree s) {
            for(var c:s.getCases()) {
                if(c.getBody() instanceof ExpressionTree e) from.accept(e,owner);
                else new TreeScanner<Void,Void>() {
                    @Override public Void visitYield(YieldTree y,Void unused) { from.accept(y.getValue(),owner);return null; }
                }.scan(c,null);
            }
        } else if(tree instanceof IdentifierTree || tree instanceof MemberSelectTree) {
            String name=tree instanceof IdentifierTree i ? i.getName().toString() : ((MemberSelectTree)tree).getIdentifier().toString();
            for(var e:owner.values.getOrDefault(name,List.of())) from.accept(e,owner);
            for(var e:fields.getOrDefault(name,List.of())) from.accept(e,owner);
            if(!owner.types.containsKey(name)) for(var set:assigned.getOrDefault(name,List.of()))
                if(set.owner.classes.getFirst().equals(owner.classes.getFirst())) from.accept(set.value,set.owner);
            var params=owner.tree.getParameters();
            for(int i=0;i<params.size();i++) if(params.get(i).getName().contentEquals(name))
                for(var call:callsTo.getOrDefault(key(owner.tree.getName().toString(),params.size()),List.of()))
                    if(fits(call,params) && targets(call,owner)) from.accept(call.tree.getArguments().get(i),call.owner);
        } else if(tree instanceof ArrayAccessTree a) from.accept(a.getExpression(),owner);
        else if(tree instanceof NewArrayTree a) {
            if(a.getInitializers()!=null) for(var e:a.getInitializers()) from.accept(e,owner);
        } else if(tree instanceof MethodInvocationTree call) {
            // reply.face(): what any record with that component was made with.
            if(call.getArguments().isEmpty() && call.getMethodSelect() instanceof MemberSelectTree)
                for(var built:recordValues.getOrDefault(name(call),List.of())) from.accept(built.tree.getArguments().get(built.argument),built.owner);
            for(var method:methodsOf.getOrDefault(key(name(call),call.getArguments().size()),List.of()))
                if(method.tree.getReturnType()!=null && method.tree.getReturnType().toString().equals("String") && targets(new Call(call,owner),method))
                    new TreeScanner<Void,Void>() {
                        @Override public Void visitReturn(ReturnTree r,Void unused) { from.accept(r.getExpression(),method);return null; }
                    }.scan(method.tree.getBody(),null);
        }
        return one;
    }
    public static void main(String[] args) throws Exception {
        var compiler=ToolProvider.getSystemJavaCompiler();
        var diagnostics=new DiagnosticCollector<JavaFileObject>();
        var made=new ArrayList<Construction>();
        try(var manager=compiler.getStandardFileManager(null,null,java.nio.charset.StandardCharsets.UTF_8);
            var paths=Files.walk(Path.of(args[0]))) {
            var files=paths.filter(p->p.toString().endsWith(".java")).sorted().map(Path::toFile).toList();
            var task=(JavacTask)compiler.getTask(null,manager,diagnostics,List.of("-proc:none"),null,manager.getJavaFileObjectsFromFiles(files));
            for(var unit:task.parse()) new TreeScanner<Void,Void>() {
                Method owner;
                final List<String> classes=new ArrayList<>();
                @Override public Void visitClass(ClassTree tree,Void unused) {
                    String simple=tree.getSimpleName().toString();
                    // An anonymous class has no name to resolve a call against; its enclosing classes stay in sight.
                    if(!simple.isEmpty()) classes.add(simple);
                    if(tree.getKind()==Tree.Kind.RECORD) records.put(simple,tree.getMembers().stream()
                            .filter(m->m instanceof VariableTree v && !v.getModifiers().getFlags().contains(javax.lang.model.element.Modifier.STATIC))
                            .map(m->((VariableTree)m).getName().toString()).toList());
                    super.visitClass(tree,unused);
                    if(!simple.isEmpty()) classes.remove(classes.size()-1);
                    return null;
                }
                @Override public Void visitMethod(MethodTree tree,Void unused) {
                    var previous=owner;
                    owner=new Method(tree,unit.getSourceFile().getName(),List.copyOf(classes),new HashMap<>(),new HashMap<>());methods.add(owner);
                    classMethods.computeIfAbsent(classes.getLast(),k->new ArrayList<>()).add(owner);
                    super.visitMethod(tree,unused);owner=previous;return null;
                }
                @Override public Void visitVariable(VariableTree v,Void unused) {
                    bind(owner==null?fields:owner.values,v.getName().toString(),v.getInitializer());
                    if(v.getType()!=null && !v.getType().toString().equals("var")) {
                        boolean text=v.getType().toString().equals("String");
                        if(owner!=null) owner.types.put(v.getName().toString(),text);
                        // A field name declared with both kinds says nothing.
                        else if(fieldTypes.containsKey(v.getName().toString()) && !Objects.equals(fieldTypes.get(v.getName().toString()),text)) fieldTypes.put(v.getName().toString(),null);
                        else fieldTypes.put(v.getName().toString(),text);
                    }
                    return super.visitVariable(v,unused);
                }
                @Override public Void visitAssignment(AssignmentTree a,Void unused) {
                    if(owner!=null) {
                        String name=a.getVariable().toString().replaceAll("^.*\\.","");
                        bind(owner.values,name,a.getExpression());
                        // A field set here is read by other methods.
                        if(!owner.types.containsKey(name)) assigned.computeIfAbsent(name,k->new ArrayList<>()).add(new Assigned(a.getExpression(),owner));
                    }
                    return super.visitAssignment(a,unused);
                }
                @Override public Void visitNewClass(NewClassTree c,Void unused) {
                    if(owner!=null)made.add(new Construction(c,owner,0));return super.visitNewClass(c,unused);
                }
                @Override public Void visitMethodInvocation(MethodInvocationTree c,Void unused) {
                    if(owner!=null)calls.add(new Call(c,owner));return super.visitMethodInvocation(c,unused);
                }
            }.scan(unit,null);
            for(var diagnostic:diagnostics.getDiagnostics()) if(diagnostic.getKind()==Diagnostic.Kind.ERROR)
                throw new IllegalArgumentException("Cannot scan Java face emitters: "+diagnostic);
        }
        for(var one:made) {
            String type=one.tree.getIdentifier().toString();
            var components=records.getOrDefault(type.substring(type.lastIndexOf('.')+1),List.of());
            if(components.size()==one.tree.getArguments().size()) for(int i=0;i<components.size();i++)
                recordValues.computeIfAbsent(components.get(i),k->new ArrayList<>()).add(new Construction(one.tree,one.owner,i));
        }
        for(var method:methods) methodsOf.computeIfAbsent(key(method.tree.getName().toString(),method.tree.getParameters().size()),k->new ArrayList<>()).add(method);
        for(var call:calls) callsTo.computeIfAbsent(key(name(call.tree),call.tree.getArguments().size()),k->new ArrayList<>()).add(call);
        for(var call:calls) {
            String name=name(call.tree);
            if(Set.of("showReaction","showReactionDelayed","forceReaction","holdReaction","showWithDeferredLine","showAmbient","showNeedTell").contains(name)
                    || name.equals("expression") && call.tree.getArguments().size()==1) {
                for(int index:faceArguments(call)) for(var value:values(call.tree.getArguments().get(index),call.owner))
                    emitted.computeIfAbsent(value,k->new TreeSet<>()).add(call.owner.file+":"+call.owner.tree.getName());
            }
        }
        // String-returning face providers include MindLife, EcologyPresentation and client overrides.
        for(var method:methods) if(Set.of("expression","face").contains(method.tree.getName().toString())
                && method.tree.getReturnType()!=null && method.tree.getReturnType().toString().equals("String")) {
            new TreeScanner<Void,Void>() {
                @Override public Void visitReturn(ReturnTree r,Void unused) {
                    for(var value:values(r.getExpression(),method))
                        emitted.computeIfAbsent(value,k->new TreeSet<>()).add(method.file+":"+method.tree.getName());
                    return null;
                }
            }.scan(method.tree.getBody(),null);
        }
        for(var entry:emitted.entrySet()) System.out.println(entry.getKey()+"\t"+String.join(";",entry.getValue()));
    }
}
