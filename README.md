# ChatGameSolver

ChatGameSolver is a client-side Fabric mod for DreamLand chat games. It reads questions from chat and shows matching answers in an on-screen HUD.

> **Test use only.** Treat suggested answers as unverified, and use the mod only for testing or where the server staff allows it.

## Question database

The mod downloads its question and answer database from [awdaw.json](https://raw.githubusercontent.com/tomisek158/ChatGameSolver/main/awdaw.json). The file is also stored in this repository at the project root.

## Build

Use JDK 21 or newer and run the Gradle wrapper from this folder:

```bash
./gradlew build
```

The mod JAR is created in `build/libs/`.
