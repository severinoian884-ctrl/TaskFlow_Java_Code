# TaskFlow - Student Scheduler

TaskFlow is a Java Swing desktop application that helps students organize tasks and keep track of deadlines.

## Features
- Account registration and login, with salted and hashed passwords
- Add, view, edit and delete tasks
- High (red), Mid (yellow) and Low (green) priority colors
- Tasks sorted by earliest due date
- Mark tasks as completed or return them to pending
- Pop-up reminders for tasks that are overdue or due within 2 days

## Project Structure
```
TaskFlow/
├── src/
│   ├── Task.java          # Task data model
│   ├── AccountStore.java  # Account creation, verification and file storage
│   └── TaskFlow.java      # GUI, task logic and main method
├── run.bat                # Build and run (Windows)
└── run.sh                 # Build and run (macOS/Linux)
```

## Data Structures and Algorithms
| Item | Use |
|---|---|
| ArrayList | Stores each user's tasks |
| HashMap | Maps usernames to account records and task lists |
| Sorting (List.sort with Comparator, TimSort) | Orders tasks by due date, O(n log n) |
| Linear traversal | Displays tasks and checks reminders, O(n) |
| PBKDF2WithHmacSHA256 | Hashes passwords with a random salt (65,536 iterations) |

## Dependencies
- Java Development Kit (JDK) 8 or later
- No external libraries; only the Java standard library is used

## System Requirements
- OS: Windows, macOS or Linux with a graphical desktop
- Suggested minimum: dual-core processor, 2 GB RAM
- Display: at least 1024 x 768
- Storage: JDK installation plus less than 1 MB for the project
- Internet: not needed to run the app

## Configuration
1. Install a JDK.
2. Make sure `java` and `javac` are on your system PATH.
3. Check with `java -version` and `javac -version`.

No other configuration is needed.

## How to Run
Extract the ZIP file first.

**Windows:** double-click `run.bat`.

**macOS/Linux:** in the project folder, run `sh run.sh`.

**Manual:**
```
javac -encoding UTF-8 -d out src/*.java
java -cp out TaskFlow
```

## How to Use
1. Click **Create Account**. Usernames are 3-20 letters, numbers or underscores; passwords need at least 6 characters.
2. Log in.
3. Click **Add Task**, fill in the details (date format `yyyy-MM-dd`), then **Save**.
4. Click a task to edit, complete or delete it.
5. View finished tasks under **Completed**.

## Data Storage and Limitations
- Accounts are saved in `.taskflow_accounts` in the user's home folder.
- Tasks are kept in memory only and are lost when the application closes.
- Reminders appear only while the application is open and a user is logged in.
