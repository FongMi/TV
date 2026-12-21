package org.schabi.newpipe.extractor.utils;

import org.mozilla.javascript.Context;
import org.mozilla.javascript.Function;
import org.mozilla.javascript.Script;

import java.util.LinkedHashMap;

import javax.annotation.Nonnull;

public final class CachedJavaScriptInterpreter implements JavaScriptInterpreter {

    private static final int MAX_SCRIPTS = 2;

    private final LinkedHashMap<String, Script> scripts = new LinkedHashMap<>(MAX_SCRIPTS, 0.75f, true);

    @Override
    public String run(@Nonnull String code, @Nonnull String functionName, String... parameters) {
        try (Context context = Context.enter()) {
            context.setInterpretedMode(true);
            var scope = context.initSafeStandardObjects();
            getCompiledScript(context, code, functionName).exec(context, scope);
            Function function = (Function) scope.get(functionName, scope);
            return function.call(context, scope, scope, parameters).toString();
        }
    }

    private synchronized Script getCompiledScript(Context context, String code, String functionName) {
        Script cached = scripts.get(code);
        if (cached != null) return cached;
        Script compiled = context.compileString(code, functionName, 1, null);
        if (scripts.size() >= MAX_SCRIPTS) scripts.remove(scripts.keySet().iterator().next());
        scripts.put(code, compiled);
        return compiled;
    }
}
