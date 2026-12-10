# SlotSync UM backend — pure JDK 21+, no Maven needed
FROM eclipse-temurin:21-jdk

WORKDIR /app

# Copy Java sources and compile at image build time
COPY src/main/java/slotsync/ ./slotsync/
RUN javac -d out slotsync/*.java

# Render provides the PORT env var; /tmp is writable for the db file
ENV PORT=8080
COPY entrypoint.sh ./
RUN chmod +x entrypoint.sh
EXPOSE 8080

ENTRYPOINT ["./entrypoint.sh"]
