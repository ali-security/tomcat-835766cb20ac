/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.tomcat.util.net;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.Assert;
import org.junit.Test;

public class TestAprEndpointCloseRace {

    @SuppressWarnings("unchecked")
    private AprEndpoint.AprSocketWrapper newClosedWrapper() throws Exception {
        AprEndpoint endpoint = new AprEndpoint();
        // close() releases the wrapper via the handler, so give the endpoint
        // a no-op handler
        endpoint.setHandler((AbstractEndpoint.Handler<Long>) Proxy.newProxyInstance(
                AbstractEndpoint.Handler.class.getClassLoader(),
                new Class<?>[] { AbstractEndpoint.Handler.class },
                new InvocationHandler() {
                    @Override
                    public Object invoke(Object proxy, Method method, Object[] args) {
                        return null;
                    }
                }));
        AprEndpoint.AprSocketWrapper wrapper =
                new AprEndpoint.AprSocketWrapper(Long.valueOf(1), endpoint);
        Field closed = SocketWrapperBase.class.getDeclaredField("closed");
        closed.setAccessible(true);
        ((AtomicBoolean) closed.get(wrapper)).set(true);
        return wrapper;
    }

    @Test
    public void testCloseBlocksOnLock() throws Exception {
        assertContends(null);
    }

    @Test
    public void testPopulateRemoteAddrBlocksOnLock() throws Exception {
        assertContends(Op.REMOTE_ADDR);
    }

    @Test
    public void testPopulateRemoteHostBlocksOnLock() throws Exception {
        assertContends(Op.REMOTE_HOST);
    }

    @Test
    public void testPopulateRemotePortBlocksOnLock() throws Exception {
        assertContends(Op.REMOTE_PORT);
    }

    @Test
    public void testPopulateLocalNameBlocksOnLock() throws Exception {
        assertContends(Op.LOCAL_NAME);
    }

    @Test
    public void testPopulateLocalAddrBlocksOnLock() throws Exception {
        assertContends(Op.LOCAL_ADDR);
    }

    @Test
    public void testPopulateLocalPortBlocksOnLock() throws Exception {
        assertContends(Op.LOCAL_PORT);
    }

    private enum Op {
        REMOTE_ADDR, REMOTE_HOST, REMOTE_PORT, LOCAL_NAME, LOCAL_ADDR, LOCAL_PORT
    }

    private void assertContends(final Op op) throws Exception {
        final AprEndpoint.AprSocketWrapper wrapper = newClosedWrapper();

        final CountDownLatch started = new CountDownLatch(1);
        final CountDownLatch finished = new CountDownLatch(1);

        Thread worker = new Thread(new Runnable() {
            @Override
            public void run() {
                started.countDown();
                if (op == null) {
                    wrapper.close();
                } else {
                    invoke(wrapper, op);
                }
                finished.countDown();
            }
        });
        worker.setDaemon(true);

        synchronized (wrapper) {
            worker.start();

            Assert.assertTrue("Worker did not start", started.await(5, TimeUnit.SECONDS));

            Assert.assertFalse("Completed while the wrapper monitor was held - not guarded",
                    finished.await(500, TimeUnit.MILLISECONDS));
            Assert.assertEquals("Worker is not blocked on the wrapper monitor",
                    Thread.State.BLOCKED, worker.getState());
        }

        Assert.assertTrue("Did not complete after the wrapper monitor was released",
                finished.await(5, TimeUnit.SECONDS));
    }

    private static void invoke(AprEndpoint.AprSocketWrapper wrapper, Op op) {
        switch (op) {
        case REMOTE_ADDR:
            wrapper.populateRemoteAddr();
            break;
        case REMOTE_HOST:
            wrapper.populateRemoteHost();
            break;
        case REMOTE_PORT:
            wrapper.populateRemotePort();
            break;
        case LOCAL_NAME:
            wrapper.populateLocalName();
            break;
        case LOCAL_ADDR:
            wrapper.populateLocalAddr();
            break;
        case LOCAL_PORT:
            wrapper.populateLocalPort();
            break;
        default:
            throw new IllegalArgumentException(String.valueOf(op));
        }
    }
}
