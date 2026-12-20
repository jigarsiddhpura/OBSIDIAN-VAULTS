javac *.java
java Main
Get-ChildItem -Path . -Filter *.class -Recurse | Remove-Item -Force