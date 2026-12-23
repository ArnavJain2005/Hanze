# Run the Smart Report Generator

The ZIP includes a ready-made app and its source code. For a first demo you only need Java 21 and a web browser. The Java app starts a small server on your computer. Your browser is the screen you use to upload files and read reports.

## 1. Open the right folder

**Windows.** In File Explorer, right-click the downloaded ZIP and choose **Extract All**. Open the extracted folder until you see **smart-report.jar**, **README.md**, **backend** and **frontend** together. Click the address bar in that folder, type `powershell`, and press Enter. PowerShell opens in the correct place.

**Ubuntu or WSL.** You can extract the ZIP in Windows as above. Open the folder containing the JAR in File Explorer, type `wsl` in the address bar, and press Enter. Alternatively, copy the ZIP into your Linux home folder and run the following in Ubuntu. These commands assume the downloaded file is named exactly as shown.

```sh
cd ~
unzip smart-report-field-mapping.zip
cd smart-report-field-mapping
ls smart-report.jar
```

Keep this folder separate from your Ecosphere checkout. There are no tokens, VPN settings or GitLab package credentials to enter.

## 2. Check Java and start the app

```sh
java -version
```

Look for version **21** in the first line. If Java is missing on Windows, install a Java 21 runtime or JDK, for example Eclipse Temurin 21, then reopen PowerShell. On Ubuntu 24.04 or WSL running Ubuntu 24.04, the following installs the runtime.

```sh
sudo apt update
sudo apt install openjdk-21-jre-headless
```

From the folder containing the JAR run the same command on Windows, Linux or macOS.

```sh
java -jar smart-report.jar
```

Wait for **Started Application** in the terminal. Leave the terminal open. Open **http://127.0.0.1:8080** in your browser. If you started the app inside WSL, you can open the URL in your Windows browser with ordinary WSL localhost forwarding. Running the same JAR directly in Windows PowerShell is another option.

If an earlier copy is running, stop it with **Ctrl+C** in its terminal before launching the new JAR. Keep the old folder until you have checked your saved layouts.

## 3. Create your first report

1. Choose **Choose JSON file**. In the extracted **try-it** folder, pick **community-solar.json**.
2. Choose **Build a layout**. Enter a title such as **Solar pilot review**. The model supplies a **Reported metrics** section. Use **Add a section** for a participant list. The arrow buttons change the order.
3. **Participants and number format** is optional. Everyone starts selected. Open it to restrict the report or change decimal separators.
4. Click **Generate report**. Click the cooperative's first net value to identify its source. Use **Download PDF** for the same report. Choose **Edit layout** to change it.
5. In the layout builder, **Save layout as .srg** downloads your choices. On another run choose **Choose .srg file** to reuse them. The original editable templates also work through this file picker.

## 4. What .srg and UTF-8 mean

.srg is the filename ending used for a report layout. UTF-8 is how the letters inside the file are stored. Keep the .srg ending. If you use the visual builder, saving handles UTF-8 automatically. In a text editor, select UTF-8 when saving and keep the filename ending .srg.

## 5. Try different inputs

The try-it folder contains eight data JSON files and three saved mappings. Its README lists the files and a figure to check for each. Select **Change model** on the layout screen to start with another file. Returning to the layout screen keeps your current choices; successfully changing models starts a new layout. The new series format accepts additional participant IDs, metrics and periods following docs/SERIES.md. For any of the three unfamiliar examples, upload the data first. On **Match your fields** choose **Load saved mapping** and select the matching .mapping.json. Click **Use these fields**, then **Build a layout**. You can also choose the fields yourself. The [field-matching walkthrough](docs/FIELD-MAPPING.md) explains each choice using the ledger.

**Choosing a template.** Upload an existing .srg or build one. In the builder choose a purpose if several fit, set the title and add an optional opening question. Choose measures under **Measures to include** for series or mapped data. Move, add or remove sections, then generate. Layouts saved by the builder can be reopened using **Edit layout visually**. The text editor handles custom headings and paragraphs in other uploaded templates.

**Reading a figure.** Select a number in the HTML report to open its source card, then choose **Back to figure**. The full source index is available at the bottom. PDF readers use the S references beside the values and the printed appendix. To see the solar report without running Java, open **samples/solar-report-design.html** in your browser.

The open tab keeps the preview, source links and matching PDF available without a time limit. Editing the layout releases that copy. Reloading or closing the tab clears it. Download the PDF if you want to keep it afterwards.

**Cash flow results.** Choose **cash-flow-results.zip** on the first screen. Pick a result from the list, for example **Pickup service**, and select **Open**. Under **Cash flow view**, choose the participant and the interest rate. Then choose **Make my report now**. To look at another result, go back with **Change the design** and select **Choose another result**. [CASH-FLOW.md](docs/CASH-FLOW.md) explains the tables and charts.

## 6. Stop or restart

Press **Ctrl+C** in the terminal that started Java. Restart with the same `java -jar smart-report.jar` command. In-memory reports vanish when the server stops. Downloads you saved on your computer remain. Refreshing the browser opens a fresh workspace.

## If something goes wrong

| What you see | What to do |
|---|---|
| Unable to access jarfile | Open the extracted folder that actually contains smart-report.jar, then repeat the launch command. |
| Java command unavailable or unsupported class version | Install Java 21 and reopen the terminal. Check `java -version` in the same terminal you use to start the app. |
| Port 8080 already in use | Run `java -jar smart-report.jar --server.port=8091` and open **http://127.0.0.1:8091**. |
| Browser cannot connect | Check for **Started Application** and the port printed by Java. Keep the terminal open. |
| Missing DERIVED result | Use the HVAC file ending in **.mock-results.json**. The plain structural export lacks the values needed for this report. |
| Unknown block or required model field unavailable | Check the template line number. Upload **hvac.srg** for HVAC, **brief.srg** for VPP or **participant-metrics.srg** for the simple series files. The visual builder offers sections supported by the uploaded model. |
| Generate is disabled | Choose a valid model and template and select at least one actor. |
| PDF renderer unavailable | Check free space and access to the operating system's temporary folder. The Java process needs permission to start a second Java process. |

For source changes, use the commands in [README.md](README.md). Rebuilding needs a **JDK**, Maven and Node. Running the JAR above only needs the Java runtime.

