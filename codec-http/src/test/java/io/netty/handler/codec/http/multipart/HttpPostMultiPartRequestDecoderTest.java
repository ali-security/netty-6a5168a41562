/*
 * Copyright 2026 The Netty Project
 *
 * The Netty Project licenses this file to you under the Apache License,
 * version 2.0 (the "License"); you may not use this file except in compliance
 * with the License. You may obtain a copy of the License at:
 *
 *   https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations
 * under the License.
 */
package io.netty.handler.codec.http.multipart;

import io.netty.buffer.Unpooled;
import io.netty.handler.codec.http.DefaultFullHttpRequest;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpVersion;
import io.netty.util.CharsetUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.io.IOException;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class HttpPostMultiPartRequestDecoderTest {

    private static String repeat(char c, int length) {
        char[] chars = new char[length];
        Arrays.fill(chars, c);
        return new String(chars);
    }

    private static FullHttpRequest multipartRequest(String contentType, String body) {
        FullHttpRequest req = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.POST, "/",
                Unpooled.copiedBuffer(body, CharsetUtil.US_ASCII));
        req.headers().set(HttpHeaderNames.CONTENT_TYPE, contentType);
        return req;
    }

    private static String simpleBody(String boundary) {
        return "--" + boundary + "\r\n" +
                "Content-Disposition: form-data; name=\"foo\"\r\n" +
                "\r\n" +
                "bar\r\n" +
                "--" + boundary + "--\r\n";
    }

    @Test
    public void testBoundaryLengthLimit() {
        // Mixed factory: in this version the memory-only factory does not track (and so never releases) its data
        HttpDataFactory factory = new DefaultHttpDataFactory();
        String boundary = repeat('a', HttpPostRequestDecoder.MAX_BOUNDARY_LENGTH);
        for (String contentType : new String[] {
                "multipart/form-data; boundary=" + boundary,
                "multipart/form-data; boundary=\"" + boundary + "\"" }) {
            FullHttpRequest req = multipartRequest(contentType, simpleBody(boundary));
            try {
                HttpPostRequestDecoder decoder = new HttpPostRequestDecoder(factory, req);
                try {
                    assertEquals(1, decoder.getBodyHttpDatas().size());
                    assertEquals("foo", decoder.getBodyHttpDatas().get(0).getName());
                } finally {
                    decoder.destroy();
                }
            } finally {
                assertTrue(req.release());
            }
        }

        final String longBoundary = boundary + 'a';
        for (String contentType : new String[] {
                "multipart/form-data; boundary=" + longBoundary,
                "multipart/form-data; boundary=\"" + longBoundary + "\"" }) {
            final FullHttpRequest req = multipartRequest(contentType, simpleBody(longBoundary));
            try {
                assertThrows(HttpPostRequestDecoder.ErrorDataDecoderException.class, new Executable() {
                    @Override
                    public void execute() {
                        new HttpPostRequestDecoder(req);
                    }
                });
                assertThrows(HttpPostRequestDecoder.ErrorDataDecoderException.class, new Executable() {
                    @Override
                    public void execute() {
                        new HttpPostMultipartRequestDecoder(req);
                    }
                });
            } finally {
                assertTrue(req.release());
            }
        }
    }

    @Test
    public void testMixedBoundaryLengthLimit() {
        String mixedBoundary = repeat('b', HttpPostRequestDecoder.MAX_BOUNDARY_LENGTH + 1);
        String body = "--a\r\n" +
                "Content-Disposition: form-data; name=\"files\"\r\n" +
                "Content-Type: multipart/mixed; boundary=" + mixedBoundary + "\r\n" +
                "\r\n" +
                "--" + mixedBoundary + "\r\n" +
                "Content-Disposition: file; filename=\"file1.txt\"\r\n" +
                "Content-Type: text/plain\r\n" +
                "\r\n" +
                "contents\r\n" +
                "--" + mixedBoundary + "--\r\n" +
                "--a--\r\n";
        final FullHttpRequest req = multipartRequest("multipart/form-data; boundary=a", body);
        try {
            assertThrows(HttpPostRequestDecoder.ErrorDataDecoderException.class, new Executable() {
                @Override
                public void execute() {
                    new HttpPostRequestDecoder(new DefaultHttpDataFactory(), req);
                }
            });
        } finally {
            assertTrue(req.release());
        }
    }

    @Test
    public void testLargeBodyWithRepetitiveBoundary() throws IOException {
        // Boundary and body consist almost entirely of the same byte, which is the worst case for a naive search
        String boundary = repeat('-', HttpPostRequestDecoder.MAX_BOUNDARY_LENGTH - 1) + 'x';
        String value = repeat('-', 1024 * 1024);
        String body = "--" + boundary + "\r\n" +
                "Content-Disposition: form-data; name=\"file\"; filename=\"file.txt\"\r\n" +
                "Content-Type: text/plain\r\n" +
                "\r\n" +
                value + "\r\n" +
                "--" + boundary + "--\r\n";
        FullHttpRequest req = multipartRequest("multipart/form-data; boundary=" + boundary, body);
        HttpDataFactory factory = new DefaultHttpDataFactory();
        try {
            HttpPostRequestDecoder decoder = new HttpPostRequestDecoder(factory, req);
            try {
                assertEquals(1, decoder.getBodyHttpDatas().size());
                FileUpload upload = (FileUpload) decoder.getBodyHttpData("file");
                assertEquals(value, upload.getString(CharsetUtil.US_ASCII));
            } finally {
                decoder.destroy();
            }
        } finally {
            assertTrue(req.release());
        }
    }
}
