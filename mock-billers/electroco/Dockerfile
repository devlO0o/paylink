# The mock is one Java file, started in source-file mode, so it needs the JDK and no build step
FROM eclipse-temurin:21-jdk-noble
WORKDIR /app
COPY ElectroCoMock.java .
EXPOSE 9101
ENTRYPOINT ["java", "ElectroCoMock.java"]
