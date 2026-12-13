package im.qianyan;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** Injected into the disposable test bundle only. Never shipped in the normal jar. */
@Component
public class FaultDataSource implements BeanPostProcessor {
    private static void pause(Connection c,int marker) throws SQLException,InterruptedException {
        try (var s=c.createStatement()) {
            s.execute("select pg_advisory_xact_lock("+marker+")");
        }
        Thread.sleep(20000);
        throw new SQLException("rehearsal did not interrupt writer");
    }
    @Override
    public Object postProcessAfterInitialization(Object bean, String name) {
        if (!(bean instanceof DataSource pool)) return bean;
        return new DelegatingDataSource(pool) {
            @Override
            public Connection getConnection() throws SQLException {
                Connection c=super.getConnection();
                if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs))
                    return c;
                var request=attrs.getRequest();
                String mode=request.getHeader("X-QY-Fault");
                if (!"PUT".equals(request.getMethod()) || mode==null) return c;
                return (Connection)Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{Connection.class}, (proxy,method,args) -> {
                        if ("rollback".equals(mode) && method.getName().equals("prepareStatement")
                                && args[0].toString().startsWith("insert into outbox")) {
                            try (var s=c.createStatement()) {
                                s.execute("select 1/0");
                            }
                        }
                        if ("commit".equals(method.getName()) && "hold-before".equals(mode))
                            pause(c,600601);
                        try {
                            Object result=method.invoke(c,args);
                            if ("commit".equals(method.getName()) && "hold-after".equals(mode))
                                pause(c,600602);
                            if ("unknown".equals(mode) && method.getName().equals("commit")) {
                                c.abort(Runnable::run);
                                throw new SQLException("commit response lost","08006");
                            }
                            return result;
                        } catch (InvocationTargetException e) {
                            throw e.getCause();
                        }
                    });
            }
        };
    }
}
