/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.trino.hadoop;

import org.apache.hadoop.conf.Configuration;
import org.apache.hadoop.fs.FileSystem;
import org.apache.hadoop.fs.s3a.S3AFileSystem;
import org.apache.hadoop.fs.s3a.S3AInternals;
import org.testng.annotations.Test;

import java.net.URI;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;
import static org.testng.Assert.fail;

/**
 * Checks S3A in the shaded JAR: the AWS SDK is relocated, complete enough to build an S3 client,
 * and not visible under its original package names.
 */
public class HadoopAwsIT
{
    private static final String SHADED_PREFIX = "io.trino.hadoop.$internal.";

    /**
     * Builds the S3 client of an S3A file system over TLS without any network access.
     */
    @Test
    public void testS3AFileSystemUsesRelocatedAwsSdk()
            throws Exception
    {
        Configuration configuration = new Configuration();
        configuration.set("fs.s3a.aws.credentials.provider", "org.apache.hadoop.fs.s3a.AnonymousAWSCredentialsProvider");
        configuration.set("fs.s3a.endpoint", "https://127.0.0.1:9");
        configuration.set("fs.s3a.endpoint.region", "us-east-1");
        configuration.set("fs.s3a.path.style.access", "true");
        configuration.set("fs.s3a.bucket.probe", "0");

        Class<? extends FileSystem> fileSystemClass = FileSystem.getFileSystemClass("s3a", configuration);
        assertEquals(fileSystemClass, S3AFileSystem.class);
        try (FileSystem fileSystem = fileSystemClass.getConstructor().newInstance()) {
            fileSystem.initialize(URI.create("s3a://trino-smoke-test/"), configuration);
            // the client type is relocated, so the method must be resolved reflectively
            S3AInternals internals = ((S3AFileSystem) fileSystem).getS3AInternals();
            Object client = S3AInternals.class.getMethod("getAmazonS3Client", String.class).invoke(internals, "test");
            assertNotNull(client);
            assertTrue(client.getClass().getName().startsWith(SHADED_PREFIX + "software.amazon.awssdk.services.s3."), client.getClass().getName());
        }

        assertClassPresent(SHADED_PREFIX + "software.amazon.awssdk.services.sts.StsClient");
        assertClassPresent(SHADED_PREFIX + "software.amazon.awssdk.services.kms.KmsClient");
        assertClassPresent(SHADED_PREFIX + "software.amazon.awssdk.transfer.s3.S3TransferManager");
        assertClassPresent(SHADED_PREFIX + "software.amazon.awssdk.http.apache.ApacheHttpClient");
        assertClassPresent(SHADED_PREFIX + "software.amazon.s3.analyticsaccelerator.S3SeekableInputStreamFactory");
        assertClassPresent(SHADED_PREFIX + "org.reactivestreams.Publisher");

        assertClassAbsent("software.amazon.awssdk.services.s3.S3Client");
        assertClassAbsent("software.amazon.s3.analyticsaccelerator.S3SeekableInputStreamFactory");
        assertClassAbsent("org.reactivestreams.Publisher");
    }

    private static void assertClassPresent(String className)
            throws ClassNotFoundException
    {
        assertNotNull(Class.forName(className));
    }

    private static void assertClassAbsent(String className)
    {
        try {
            Class.forName(className);
            fail("Class must not be on the classpath: " + className);
        }
        catch (ClassNotFoundException expected) {
        }
    }
}
