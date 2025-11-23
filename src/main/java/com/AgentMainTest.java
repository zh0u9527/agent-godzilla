package com;

import java.lang.instrument.Instrumentation;
import java.lang.instrument.UnmodifiableClassException;

public class AgentMainTest {

    public static void agentmain(String agentArgs, Instrumentation inst) {

        Constant001.logger.info("init agent");

        // Step 1：先检查列表中是否存在已加载的中间件类
        Class<?> matchedClass = null;
        for (Class<?> clazz : inst.getAllLoadedClasses()) {
            if (Constant001.WEB_SERVER_LIST.contains(clazz.getName())) {
                matchedClass = clazz;
                Constant001.logger.info("found predefined middleware class: " + clazz.getName());
                break;
            }
        }

        // Step 2：如果没有找到，则进行自动识别 doFilter
        if (matchedClass == null) {
            Constant001.logger.info("no predefined middleware found, start auto scanning doFilter...");

            for (Class<?> clazz : inst.getAllLoadedClasses()) {
                try {
                    if (findWebMiddlewareFilter(clazz)) {
                        // 列表中已由 findWebMiddlewareFilter() 自动添加
                        matchedClass = clazz;
                        Constant001.logger.info("auto detected middleware filter class: " + clazz.getName());
                        break;
                    }
                } catch (Throwable ignored) {
                }
            }
        }

        if (matchedClass == null) {
            Constant001.logger.severe("agent did not find any valid web middleware filter class.");
            return;
        }

        // Step 3：添加 Transformer 并触发字节码重写
        inst.addTransformer(new MyTransformer(), true);

        try {
            Constant001.logger.info("retransforming class: " + matchedClass.getName());
            inst.retransformClasses(matchedClass);
        } catch (UnmodifiableClassException e) {
            Constant001.logger.severe("exception retransforming class: " + matchedClass.getName());
            throw new RuntimeException(e);
        }

        Constant001.logger.info("success...");
    }

    /**
     * agent在注入之前直接判断是否存在一个类方法名为doFilter，且参数为ServletRequest request, ServletResponse response, FilterChain chain，如果存在，则将该类全路径名添加到ArrayList<String> WEB_SERVER_LIST中，放在第一个。
     * 注意满足doFilter函数参数的类优先从Web中间件当中获取！这个非常重要，你应该使用一个非常合理的方法来判断是开发者自定义的Filter还是中间件中的Filter。且注意jdk版本的兼容性，比如jdk8与jdk17不同版本对HttpRequestServlet所使用命名空间的差异。
     * @param clazz
     * @return
     */
    private static boolean findWebMiddlewareFilter(Class<?> clazz) {

        final String[] servletRequestNames = {
                "javax.servlet.ServletRequest",
                "jakarta.servlet.ServletRequest"
        };
        final String[] servletResponseNames = {
                "javax.servlet.ServletResponse",
                "jakarta.servlet.ServletResponse"
        };
        final String[] filterChainNames = {
                "javax.servlet.FilterChain",
                "jakarta.servlet.FilterChain"
        };

        String className = clazz.getName();

        boolean isMiddlewarePackage = className.startsWith("org.apache.catalina") ||
                className.startsWith("org.apache.coyote") ||
                className.startsWith("org.eclipse.jetty") ||
                className.startsWith("io.undertow") ||
                className.startsWith("com.sun.net.httpserver") ||
                className.startsWith("weblogic.") ||
                className.startsWith("com.ibm.ws.");

        for (java.lang.reflect.Method method : clazz.getDeclaredMethods()) {

            if (!"doFilter".equals(method.getName())) {
                continue;
            }

            Class<?>[] params = method.getParameterTypes();
            if (params.length != 3) {
                continue;
            }

            boolean match = false;
            for (String req : servletRequestNames) {
                for (String res : servletResponseNames) {
                    for (String chain : filterChainNames) {
                        if (params[0].getName().equals(req) &&
                                params[1].getName().equals(res) &&
                                params[2].getName().equals(chain)) {
                            match = true;
                            break;
                        }
                    }
                }
            }

            if (!match) {
                continue;
            }

            Constant001.logger.info("find doFilter signature in class: " + className);

            if (isMiddlewarePackage) {
                Constant001.logger.info("identify as middleware filter: " + className);
                Constant001.WEB_SERVER_LIST.add(0, className);
            } else {
                Constant001.logger.info("identify as developer custom filter: " + className);
                Constant001.WEB_SERVER_LIST.add(className);
            }

            return true;
        }

        return false;
    }
}
