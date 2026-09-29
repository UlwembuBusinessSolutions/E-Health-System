# How to upload your changes to GitHub

Follow these steps to upload the project's **Backend** and **Frontend** folders using `push-to-github.ps1`.

**First time using this computer?** Ask your developer to check that Git is installed and that the script is set up with your name, email, and GitHub access. Once that is done, you can use the steps below each time.

## 1. Save your work

Save the files you have been editing. In VS Code, choose **File → Save All**.

The script collects changes across the project, including new and deleted files. Make sure all the work in this folder is ready to share.

## 2. Open PowerShell

Press the **Windows key**, type **PowerShell**, and open **Windows PowerShell**.

Keep this window open for the remaining steps. You can tell the script where your project is in the next command.

## 3. Start the script

On this computer, copy this command, paste it into PowerShell, and press **Enter**:

```powershell
& "C:\Users\ephra\Downloads\New folder\E-health\push-to-github.ps1" -RepoPath "C:\Users\ephra\Downloads\New folder\E-health"
```

**On another computer, replace the two paths:**

- The first path is where `push-to-github.ps1` is saved, including the filename.
- The path after `-RepoPath` is your project folder. It must contain both `Backend` and `Frontend` in the same Git repository.

For example, if the script is in `C:\Tools` and the project is in `D:\Projects\E-health`, use:

```powershell
& "C:\Tools\push-to-github.ps1" -RepoPath "D:\Projects\E-health"
```

Keep the `&` at the beginning and the quotation marks around both paths. The script and project can be in different folders.

This copy of the script already has Ephra's project folder saved as its default. You can leave off `-RepoPath` when using that folder. Passing `-RepoPath` selects a different folder for that run.

## 4. Describe your changes

If the script asks for a **commit message**, type a short description of what you changed. For example:

```text
Updated the appointment booking screen
```

Press **Enter** to continue. You can also press Enter without typing anything to use an automatic description.

If it does not ask for a message, your changes have already been saved in Git. The script will continue with the upload.

## 5. Check that it finished

Wait until the script finishes. Both uploads succeeded when you see this exact message:

```text
Done. Backend -> dev-backend-ulwembu, Frontend -> dev-frontend-ulwembu.
```

If you see `Press Enter to close this window`, read the result first, then press **Enter**.

**Seeing only “Pushed Backend” is not enough.** The frontend upload can still fail after the backend has uploaded successfully.

The script uploads code to GitHub. Updating the live website is a separate step handled by your developer. Files outside `Backend` and `Frontend`, such as this guide, are not uploaded by this script.

## If something goes wrong

Leave the window open and read the error. Use this table to decide what to do:

| Message you see | What to do |
| --- | --- |
| `non-fast-forward`, `fetch first`, or `rejected` | GitHub has changes that need to be combined with yours. Send the error to your developer so they can combine the changes before you try again. |
| `conflict`, `unfinished merge`, or `unfinished rebase` | Some changes still need to be sorted out. Ask your developer to finish resolving them. |
| `Authentication failed`, `403`, or a token error | Ask your developer to check your GitHub access and update the script's sign-in details. |
| `running scripts is disabled` | Ask your developer to enable the script using your company's approved PowerShell settings. |
| `push-to-github.ps1` is “not recognized” | Check the first path in step 3. It must point to the script file. If the file is missing, ask your developer for help setting it up. |
| `Cannot open project folder`, `Cannot find a Git repository`, or `No Backend/` / `No Frontend/` | Check the path after `-RepoPath`. Choose the main project folder containing both `Backend` and `Frontend`. Ask your developer if you are unsure. |
| `git` is “not recognized” | Ask your developer to install or set up Git, then reopen PowerShell. |

Running the script again will not fix a rejected upload caused by changes on GitHub. Your developer needs to combine those changes first. A rejected upload does not automatically mean there are conflicting files.

Send **the error message**, not the contents of the script: the script contains private sign-in information. If the backend succeeded and the frontend failed, tell your developer that too.

## Other scripts: server checks

`gather-server-info.ps1` and `gather-server-info-2.ps1` collect information to help a developer investigate server problems. They do not upload your work or change server settings.

Use these only when your developer asks for a server check. Ask them to open **Windows PowerShell as Administrator on the server**, in the folder containing the scripts.

For the first check, paste this command and press **Enter**:

```powershell
.\gather-server-info.ps1
```

If the developer asks for the follow-up check, run:

```powershell
.\gather-server-info-2.ps1
```

Wait for the `DONE` message. Have your developer review the output before sharing it, because it can include private server settings.
