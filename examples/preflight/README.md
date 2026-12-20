# Find a missing CSV before a load test

The Checkout Thread Group points to an old filename. Use Feather Wand to find the broken reference and check the fix locally. The sample uses one Debug Sampler and makes no network requests.

## Get the example

[Install Feather Wand](https://jmeter.ai/quickstart/) and restart JMeter. Save [checkout.jmx](checkout.jmx) and [orders.csv](orders.csv) in the same folder. On Windows, you can use PowerShell in a new folder.

```powershell
$sample = "https://raw.githubusercontent.com/QAInsights/jmeter-ai/main/examples/preflight"
Invoke-WebRequest "$sample/checkout.jmx" -OutFile checkout.jmx
Invoke-WebRequest "$sample/orders.csv" -OutFile orders.csv
```

## Check, fix and repeat

1. Open **File > Open** in JMeter and choose **checkout.jmx**. Select **Checkout** in the tree.
2. Open **Run > Workload Designer**. Keep the default Load settings. Under **Workload Preflight**, click **Check plan**.
3. Look for **Local CSV file is missing**. Click **Select in plan** to jump to **Checkout data**.
4. Change **Filename** from `orders-old.csv` to `orders.csv`. Select **Checkout** and save the plan.
5. Open **Run > Workload Designer** again. Click **Recheck** or **Check plan**, depending on your version. The missing-file warning should disappear.

You can close the designer. Preflight checks the local file path without reading the order data, applying a workload or starting a test. For distributed runs, check the file on each generator too.
