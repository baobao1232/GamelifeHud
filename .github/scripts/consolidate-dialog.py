from pathlib import Path
def edit(path, fn):
    p=Path(path); p.write_text(fn(p.read_text(encoding='utf-8')),encoding='utf-8')
edit('pom.xml',lambda s:s.replace('<module>hudengine-paper</module>','<module>hudengine-dialog</module>\n        <module>hudengine-paper</module>'))
deps = [
('org.spigotmc','spigot-api','1.21.8-R0.1-SNAPSHOT','provided'),
('me.clip','placeholderapi','2.11.6','provided'),
('com.google.code.gson','gson','2.11.0','provided'),
*[('net.kyori',a,'4.24.0','compile') for a in ['adventure-api','adventure-text-minimessage','adventure-text-serializer-gson','adventure-text-serializer-plain','adventure-text-serializer-legacy']],
('net.kyori','adventure-text-serializer-bungeecord','4.4.1','compile'),
('ai.resourcepack','common','0.9.1','compile'),
('ai.resourcepack','dialog-runtime','0.3.0','compile'),
('org.junit.jupiter','junit-jupiter','5.11.4','test'),
('org.junit.platform','junit-platform-launcher','1.11.4','test')]
xml=''.join(f'<dependency><groupId>{g}</groupId><artifactId>{a}</artifactId><version>{v}</version><scope>{s}</scope>'+('<exclusions><exclusion><groupId>com.google.code.gson</groupId><artifactId>*</artifactId></exclusion><exclusion><groupId>net.md-5</groupId><artifactId>*</artifactId></exclusion><exclusion><groupId>org.jetbrains</groupId><artifactId>*</artifactId></exclusion></exclusions>' if s=='compile' else '')+'</dependency>\n' for g,a,v,s in deps)
Path('hudengine-dialog/pom.xml').write_text('''<project xmlns="http://maven.apache.org/POM/4.0.0">
<modelVersion>4.0.0</modelVersion>
<parent><groupId>io.github.nacvark</groupId><artifactId>hudengine-parent</artifactId><version>1.0.0-SNAPSHOT</version></parent>
<groupId>ai.resourcepack</groupId><artifactId>dialog-engine-embedded</artifactId><version>0.9.1</version>
<name>GameLifeHUD Dialog Engine</name>
<repositories>
<repository><id>spigot</id><url>https://hub.spigotmc.org/nexus/content/repositories/snapshots/</url></repository>
<repository><id>placeholderapi</id><url>https://repo.extendedclip.com/releases/</url></repository>
<repository><id>resourcepack-ai</id><url>https://repo.resourcepack.ai</url></repository>
</repositories>
<dependencies>'''+xml+'''</dependencies>
<build><plugins><plugin><groupId>org.apache.maven.plugins</groupId><artifactId>maven-shade-plugin</artifactId><executions><execution><phase>package</phase><goals><goal>shade</goal></goals><configuration>
<createDependencyReducedPom>false</createDependencyReducedPom>
<filters><filter><artifact>*:*</artifact><excludes><exclude>META-INF/*.SF</exclude><exclude>META-INF/*.RSA</exclude><exclude>META-INF/*.DSA</exclude></excludes></filter></filters>
<relocations>
<relocation><pattern>ai.resourcepack.common</pattern><shadedPattern>ai.resourcepack.dialogs.libs.common</shadedPattern></relocation>
<relocation><pattern>ai.resourcepack.dialogruntime</pattern><shadedPattern>ai.resourcepack.dialogs.libs.dialogruntime</shadedPattern></relocation>
<relocation><pattern>net.kyori</pattern><shadedPattern>ai.resourcepack.dialogs.libs.kyori</shadedPattern></relocation>
</relocations>
<transformers><transformer implementation="org.apache.maven.plugins.shade.resource.ServicesResourceTransformer"/></transformers>
</configuration></execution></executions></plugin></plugins></build></project>''',encoding='utf-8')
# Keep original Gradle build and all assets/tests for reference; Maven is the primary build.
# Avoid transitive unrelocated runtime libraries leaking into the host.
for path in ['hudengine-paper/pom.xml','hudengine-plugin/pom.xml']:
    edit(path,lambda s:s.replace('<artifactId>dialog-engine-embedded</artifactId>\n            <version>0.9.1</version>','<artifactId>dialog-engine-embedded</artifactId>\n            <version>0.9.1</version>\n            <exclusions><exclusion><groupId>*</groupId><artifactId>*</artifactId></exclusion></exclusions>'))
import re
for path in ['.github/workflows/build.yml','.github/workflows/release.yml']:
    edit(path,lambda s:re.sub(r'(?m)^      - name: (?:Checkout forked Dialog Engine[^\n]*|Set up Gradle[^\n]*|Build forked Dialog Engine[^\n]*|Install forked shaded runtime[^\n]*|Build and install embedded Dialog Engine[^\n]*)\n[\s\S]*?(?=^      - name:|\Z)','',s))
Path('BUILD_GAMELIFEHUD.bat').write_text('@echo off\ncd /d "%~dp0"\ncall mvnw.cmd --batch-mode --no-transfer-progress clean package\nexit /b %errorlevel%\n',encoding='utf-8')
