FROM eclipse-temurin:21-jdk
WORKDIR /app
COPY AquaCoMock.java .
RUN javac AquaCoMock.java
EXPOSE 9102
ENTRYPOINT ["java", "AquaCoMock"]
