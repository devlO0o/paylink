FROM eclipse-temurin:21-jdk
WORKDIR /app
COPY TopUpNetMock.java .
RUN javac TopUpNetMock.java
EXPOSE 9103
CMD ["java", "TopUpNetMock"]
