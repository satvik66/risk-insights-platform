# Private serverless demo

The Lambda function **satvik-fraud-lab-v1** runs a Python port of the Java v1 rules in us-east-1. It serves the same HTML lab and uses a DynamoDB Standard table of the same name. Only signed AWS invocations are used. No public URL, gateway, always-on server, scheduled triggers or Kafka broker are required.

## Test in the AWS console

Open [Lambda → Test](https://us-east-1.console.aws.amazon.com/lambda/home?region=us-east-1#/functions/satvik-fraud-lab-v1?tab=testing). Use [example.json](example.json) as the event. Expect DECLINE with 85 points. Invoke again with the same event to see the stored decision. To read the last 20 decisions use:

```json
{"op":"recent","tenant":"demo"}
```

## Use the dashboard

From this project directory on a machine with Python 3.10+ and an AWS profile authorized for lambda:InvokeFunction on the function:

```sh
python3 -m pip install boto3
python3 cloud/preview.py
```

Open [localhost:8080](http://127.0.0.1:8080). The preview forwards same-origin requests to Lambda using the local AWS SDK credentials. Keep those credentials out of the browser and repository. The page, risk scoring and history come from AWS. The local process only bridges browser requests to signed invocations. Stop it with Ctrl+C.

## Limits and operations

- Use synthetic data only. Tenants lab, demo and check are fixed demo namespaces. All callers authorized to invoke the function can access all three.
- Each tenant stores up to 100 events in one versioned record. Conditional writes prevent lost updates. A full tenant refuses new IDs. Repeated IDs remain readable. The function cannot delete data. An administrator can deliberately reset a demo by deleting that tenant item, losing its history.
- Python 3.13, 128 MB, six-second timeout. The role only permits GetItem and PutItem on the demo table. No CloudWatch logging permissions. Lambda errors surface through the invocation response.
- DynamoDB uses 5 provisioned read units and 5 write units with no autoscaling. Replacing the record costs more capacity as it grows. Space out tests if throttled. This is a small interactive demo. Keep the millions-row replay on the local Java path.
- Check [Lambda pricing](https://aws.amazon.com/lambda/pricing/) and [DynamoDB pricing](https://aws.amazon.com/dynamodb/pricing/provisioned/). Free allowances are shared with other usage and provide no hard billing cap.
- To package source changes from this directory, run `python3 -m zipfile -c lab.zip cloud/handler.py src/main/resources/static/index.html`. The Lambda entry point is handler.main. Upload only after testing. The optional [EC2 guide](EC2.md) is separate and can incur charges.
- To retire the demo, remove the Lambda function, then the DynamoDB table if you no longer need its data, then the DemoLedger inline policy and its dedicated execution role.

## Monitoring

Open the [CloudWatch dashboard](https://us-east-1.console.aws.amazon.com/cloudwatch/home?region=us-east-1#dashboards/dashboard/satvik-fraud-lab-v1) in the AWS account hosting the demo. [Dashboard JSON](ops/cloudwatch.json) records its configuration.

The default 24-hour view uses five-minute intervals. It shows Lambda invocations, errors and throttles, p95 duration, peak concurrency, DynamoDB consumed capacity and read/write throttles. Capacity graphs report summed consumption per interval, not provisioned units per second. The default service metrics cover the private demo. They cannot distinguish ALLOW, REVIEW or DECLINE. HTTP-like status codes returned inside a successful function response also do not count as Lambda execution failures. An idle demo may show gaps.

The CI workflow publishes a tested ZIP and leaves deploying it to the AWS account owner. It does not assume an IAM role or change the running function.
