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

1. Drop a JSON or ZIP file onto the upload box, click **Choose a file** (for example **community-solar.json** in the **try-it** folder), or click one of the three bundled examples under **Try an example** (**Energy business case**, **HVAC model**, or **Cash flow results**).
2. On **Set up your report**, choose **Make my report now** (recommended) for an immediate full report, or **Pick the sections** to build one yourself. **Open a saved design** lets you reuse a `.srg` file.
3. If you chose **Pick the sections**, enter a title such as **Solar pilot review**. Click **show table Participants** (or drag it from the palette) to add a participant list. Drag blocks, or use their arrow buttons, to change the order.
4. Expand **Who is included, and number style** inside the settings bar at the top to restrict participants or change decimal separators.
5. Click **Make the report →** in the sticky action bar at the top of the design area. On **Your report**, click any figure in the preview to see its source. Use **Save the PDF** to download a matching PDF named after your report title. Choose **Change the design** (or click **Report setup** in the top step bar) to return without losing your choices.
6. Click **Save this design** to download a `.srg` file you can reopen later with **Open a saved design**.

### Charts and arranging the report

The quickest path is **Make my report now**. It picks every section, figure and participant, adds the charts the app suggests for your data, and opens the finished report.

To choose for yourself, use the blocks described in the next section, or the list:

1. On **Set up your report** choose **Pick the sections**, then **List**. Then add or remove sections as before.
2. Under **Charts and diagrams** the app lists only the charts that fit your file and the sections, figures and participants you chose. Suggested charts are already ticked. Tick or untick a chart to include it or leave it out. For a ticked chart you can:
   - type a **Chart title** or **Caption** (leave them empty to keep the suggested text);
   - pick the **Measure to show** or **Measures to show**, when the chart offers more than one;
   - untick some **Participants in this chart**, when the chart compares participants. A chart never shows anyone who is not in the report.
   The e3value **diagram** is listed but never ticked for you. Tick it if you want the model picture, and use **Edit in e3value mode** to change it.
3. Click **Make the report →**.
4. On **Your report**, in the **List** view, **Report elements** lists the table sections and charts in report order. Drag an element to a new place, or use its **↑** and **↓** buttons (these also work with the keyboard and on touch screens). **×** removes an element. **Add a table or chart…** puts it back. **Sources** always stays last.
5. After any change, click **Update preview**. **Save the PDF** stays disabled until the preview is up to date, so the PDF always matches what you see.
6. Choose **Change the design**, then **Save this design**, to keep the order and chart settings in a .srg file. When you open it again, **Change the design on screen** restores the charts and their places.

Charts are pictures made by the server from figures that are already in the report's tables. Under each chart, **Plotted figures: S…** lists the Sources entries of the plotted values. Older .srg files still work. They get the suggested charts automatically in a **Visualizations** section before Sources. [Visualizations](docs/VISUALIZATIONS.md) explains the chart types and the layout file format.

### Changing the e3value diagram

1. On **Set up your report** click **Open e3value mode**. It is also in the builder, in the diagram's settings and on **Your report**.
2. Your file opens as an e3value diagram. Drag a box to move it, or drag its corner to resize it. Click any part to change it on the right.
3. Add actors, market segments, value activities, customer needs and boundary elements on the left.
4. To add an exchange, drag the round handle of a participant onto a partner, or choose the partner on the right. Then name what each side gives. Click the arrow between the two names to turn it around.
5. **Undo**, **Redo** and **Arrange** are at the top. **Back to my file** restores the diagram from your file.
6. Click **Use in report**. The report says that the diagram was edited. The figures stay those of your file, because the app does not calculate.

**Save this design** keeps the edited diagram in the .srg file. If your file has no value exchanges, only the participants are shown and you can draw the exchanges yourself.

### Building the report with blocks

**Pick the sections** opens a block workspace in the style of Scratch. The stack on the right is your report, from top to bottom.

1. Blocks to add are on the left: blue for tables, purple for charts, orange for text. Drag one into the stack. A grey space shows where it will snap in. You can also click a block, or press Enter on it, to add it at the end.
2. A chart draws from a table. If that table is not in the report yet, the block says **Also adds the table …** and brings it along.
3. Drag a block in the stack to move it. On a touch screen, drag by the dots on its left. The **↑** and **↓** buttons do the same.
4. To remove a block, drag it back to the palette (or drop it on the remove area) or click its close button. **Undo** and **Redo** (or **Ctrl+Z** and **Ctrl+Y** outside text fields) reverse and reapply changes across both **Blocks** and **List** views, including adding, moving, removing, splitting, joining, chart settings, and replacing a layout with **Make my report now**. Press **Esc** while dragging to cancel. After removing a block, a short banner also offers **Undo removal**.
5. **write heading** and **write paragraph** add your own plain text between tables and charts. Empty text blocks are not printed.
6. The settings button on a chart block opens its title, caption, measures and participants.
7. A section with several tables, such as one per participant, has a **Split** button. It turns the section into one block per table, so you can put a table next to its chart or leave one out. **Join** puts them back together. A table you remove waits with the blue blocks. The **List** view has the same buttons.
8. Click the green flag, or **Make the report →**. On **Your report** (desktop), the report stack sits on the left with a collapsible **Add block** palette and an in-place **Report settings** panel (participants, cash flow view, figures, and number style), while the live preview fills the right side and the sticky toolbar holds the title, **Undo**, **Redo**, status pill, **Update preview**, and **Save the PDF**. On phones and small tablets, switch between **Preview** (shown first) and **Edit**, with the main action pinned at the bottom.

The **List** button switches to the list view. Both edit the same report, share the same **Undo** / **Redo** history, and save the same `.srg` file. Your Blocks/List choice is remembered in your browser; no uploaded data, file names, participant names, or titles are stored.

## 4. What .srg and UTF-8 mean

.srg is the filename ending used for a report layout. UTF-8 is how the letters inside the file are stored. Keep the .srg ending. If you use the visual builder, saving handles UTF-8 automatically. In a text editor, select UTF-8 when saving and keep the filename ending .srg.

## 5. Try different inputs

The try-it folder contains eight data JSON files and three saved mappings. Its README lists the files and a figure to check for each. Select **Change file** on the setup screen to start with another file. Your design stays until the new file has opened. If it has changes you did not save, the app asks first. The new series format accepts additional participant IDs, metrics and periods following docs/SERIES.md. For any of the three unfamiliar examples, upload the data first. Open **How we read this file**, then **Change how this file is read**. Choose **Load saved choices** and select the matching .mapping.json. Click **Use these choices**, then **Pick the sections**. You can also choose the fields yourself. The [field-matching walkthrough](docs/FIELD-MAPPING.md) explains each choice using the ledger.

**Choosing a template.** Upload an existing .srg or build one. In the builder choose a purpose if several fit, set the title and add an optional opening question. Choose measures under **Measures to include** for series or mapped data. Move, add or remove sections, then generate. Open a saved design with **Change the design on screen**. The text editor handles custom headings and paragraphs in other uploaded templates.

**Reading a figure.** Select a number in the HTML report to open its source card, then choose **Back to figure**. The full source index is available at the bottom. PDF readers use the S references beside the values and the printed appendix. To see the solar report without running Java, open **samples/solar-report-design.html** in your browser.

The open tab keeps the preview, its source links and the PDF. Making another report, reloading or closing the tab clears them. Download the PDF if you want to keep it. If the server has already forgotten a report (after 15 minutes) before the tab loaded all of it, the page says **Preview expired**. Click **Update preview** to make it again.

**Unsaved work.** The app asks before it replaces a design you changed but did not save. **Save the PDF** does not save the design; use **Save this design** for that. If a new report fails or you click **Cancel**, your design and the last preview stay.

**Cash flow results.** Click **Cash flow results** under **Try an example**, or upload **cash-flow-results.zip** or **ecosphere-examples.zip** on the first screen. Results are grouped by kind, and archives with more than eight results include a **Filter results** box. Pick a result such as **Pickup service** or **Growth evaluation** and select **Open**. Under **Cash flow view** (on **Set up your report**, or inside **Report settings** right on **Your report**), choose the participant and the interest rate, then click **Make my report now** or **Update preview**. To look at another result, go back with **Change the design** (or click **Your file** in the step bar) and select **Choose another result**. [CASH-FLOW.md](docs/CASH-FLOW.md) explains the tables and charts.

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
| A table in this layout is not available | The design places a single table of a participant or figure that is not selected or not in this file. Open it with **Change the design on screen**, which removes that table, or select the participant again. |
| A chart disappeared from the list | Charts depend on the sections, figures and participants you chose. Add the section the chart reads (for example **Running total of that value** for the trend line), or select more participants. |
| Save the PDF is disabled on the report page | You changed the order or a chart. Click **Update preview** first. |
| Visualization … is not available | The saved design asks for a chart that the current file or selection cannot support. Open it with **Change the design on screen**, which removes charts that no longer fit, or edit the `!visual` line. |
| The report took too long | The app stops after 30 seconds of work before the PDF, or 45 seconds for the PDF. Choose fewer sections, charts or participants. |
| This drawing is not complete | An e3value drawing holds 24 participants. Select fewer participants to draw the rest in another report. |
| Numbers without a % sign | The file does not say whether 0.08 means 8% or 0.08%. Open **Change how this file is read** and choose. |
| PDF renderer unavailable | Check free space and access to the operating system's temporary folder. The Java process needs permission to start a second Java process. |

For source changes, use the commands in [README.md](README.md). Rebuilding needs a **JDK**, Maven and Node. Running the JAR above only needs the Java runtime.

