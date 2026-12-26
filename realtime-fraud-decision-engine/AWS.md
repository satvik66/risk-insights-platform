# Private demo on AWS

Use a dedicated Linux EC2 test instance managed by AWS Systems Manager. This guide assumes a running instance with recent Docker, Git, outbound access to GitHub, Docker Hub and Maven Central, and an authorized Session Manager connection. No inbound web port is needed. Confirm account, region and instance charges before provisioning. This guide creates no cloud infrastructure.

In a Session Manager shell on the test instance, as a user with Docker access:

```sh
git clone --single-branch --branch feature/realtime-fraud-decision-engine https://github.com/satvik66/risk-insights-platform.git fraud-demo
cd fraud-demo/realtime-fraud-decision-engine
git rev-parse HEAD
docker build -t fraud-lab:v1 .
docker run -d --name fraud-lab --restart unless-stopped \
  -p 127.0.0.1:8080:8080 --memory 512m \
  -e JAVA_TOOL_OPTIONS=-Xmx256m fraud-lab:v1
docker logs fraud-lab
curl -f http://127.0.0.1:8080/recent/lab
```

Verify the commit before building. An empty JSON array is the expected response on first startup. Kafka is optional and disabled here. The ledger survives a container restart but is removed with the container.

On your workstation with AWS CLI and the Session Manager plugin, set AWS_REGION and INSTANCE_ID for the demo. Start an [SSM tunnel](https://docs.aws.amazon.com/systems-manager/latest/userguide/session-manager-working-with-sessions-start.html):

```sh
aws ssm start-session --region "$AWS_REGION" --target "$INSTANCE_ID" \
  --document-name AWS-StartPortForwardingSession \
  --parameters '{"portNumber":["8080"],"localPortNumber":["18080"]}'
```

Open http://localhost:18080 while the session runs. Use synthetic examples only. Do not expose the unauthenticated service through an internet-facing load balancer. To clean up, end the tunnel and run `docker rm -f fraud-lab` on the test instance. Removing the container does not stop EC2 or storage billing. Retire dedicated resources separately when finished.
