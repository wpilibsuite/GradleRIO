package org.wpilib.gradlerio.deploy

import org.wpilib.deployutils.deploy.artifact.PlannedFiles
import spock.lang.Specification
import spock.lang.TempDir

class StorageCheckTest extends Specification {
    @TempDir File tempDir

    static final long MB = 1024 * 1024

    File localFile(String name, long size) {
        File f = new File(tempDir, name)
        f.withOutputStream { it.write(new byte[size]) }
        return f
    }

    // df -Pk reports 1024-byte blocks
    static String availableLine(long availableMb) {
        "A\t${availableMb * 1024}"
    }

    static String fileLine(String path, long size) {
        "F\t${size}\t${path}"
    }

    def "New files cost their exact size"() {
        given:
        def plan = PlannedFiles.of([
            '/home/systemcore/wpilib/classpath/robot.jar': localFile('robot.jar', 10 * MB),
            '/home/systemcore/wpilib/classpath/tiny.jar' : localFile('tiny.jar', 1),
        ])

        when:
        def result = StorageCheck.evaluate(plan, availableLine(100)).get()

        then:
        result.availableBytes == 100 * MB
        result.requiredBytes == 10 * MB + 1
        result.fits(16 * MB)
    }

    def "Overwritten files only cost the difference in size"() {
        given:
        def plan = PlannedFiles.of(['/home/systemcore/robot.jar': localFile('robot.jar', 10 * MB)])
        def output = [
            availableLine(1),
            fileLine('/home/systemcore/robot.jar', 9 * MB),
        ].join('\n')

        when:
        def result = StorageCheck.evaluate(plan, output).get()

        then:
        result.requiredBytes == 1 * MB
        result.fits(0)
        !result.fits(1)
    }

    def "A deploy that frees space fits even on a full disk"() {
        given:
        def plan = PlannedFiles.of(['/home/systemcore/robot.jar': localFile('robot.jar', 1 * MB)])
        def output = [
            availableLine(0),
            fileLine('/home/systemcore/robot.jar', 5 * MB),
        ].join('\n')

        when:
        def result = StorageCheck.evaluate(plan, output).get()

        then:
        result.requiredBytes == -4 * MB
        result.fits(16 * MB)
    }

    def "Files deleted by a cleaned directory are credited back"() {
        given:
        def dir = '/home/systemcore/wpilib/classpath'
        def plan = new PlannedFiles([("${dir}/vendor-2.0.jar".toString()): localFile('vendor-2.0.jar', 20 * MB)], [dir] as Set)
        def output = [
            availableLine(5),
            fileLine("${dir}/vendor-1.0.jar", 20 * MB),
            fileLine("${dir}/nested/old.jar", 2 * MB),
            fileLine('/home/systemcore/wpilib/classpath-other/keep.jar', 50 * MB),
        ].join('\n')

        expect:
        // The old vendor jar and the nested jar are deleted; the sibling directory is untouched
        StorageCheck.evaluate(plan, output).get().requiredBytes == -2 * MB
    }

    def "A file in a cleaned directory is credited only once"() {
        given:
        def dir = '/home/systemcore/deploy'
        def plan = new PlannedFiles([("${dir}/paths.json".toString()): localFile('paths.json', 3 * MB)], [dir] as Set)
        def output = [
            availableLine(100),
            fileLine("${dir}/paths.json", 1 * MB),
            fileLine("${dir}/paths.json", 1 * MB),
        ].join('\n')

        expect:
        StorageCheck.evaluate(plan, output).get().requiredBytes == 2 * MB
    }

    def "Only files and cleaned directories under the root are kept"() {
        given:
        def kept = localFile('kept.jar', 1)
        def plan = new PlannedFiles([
            '/home/systemcore/wpilib/classpath/kept.jar': kept,
            '/home/systemcore-other/skipped.jar'        : localFile('skipped.jar', 1),
            '/tmp/skipped.bin'                          : localFile('skipped.bin', 1),
        ], ['/home/systemcore/deploy', '/media/usb'] as Set)

        when:
        def filtered = StorageCheck.under(plan, '/home/systemcore')

        then:
        filtered.files == ['/home/systemcore/wpilib/classpath/kept.jar': kept]
        filtered.cleanedDirectories == ['/home/systemcore/deploy'] as Set
    }

    def "Missing or unusable free space is reported as unknown"() {
        given:
        def plan = PlannedFiles.of(['/home/systemcore/robot.jar': localFile('robot.jar', 1)])

        expect:
        !StorageCheck.evaluate(plan, output).isPresent()

        where:
        output << [
            null,
            '',                                              // dry run session
            fileLine('/home/systemcore/robot.jar', 1),       // df printed nothing
            'A\tlots',                                       // unparseable number
        ]
    }

    def "Query script reads free space once and finds existing files"() {
        given:
        def plan = new PlannedFiles(
            [("/home/systemcore/it's here/a.txt".toString()): localFile('a.txt', 1)],
            ['/home/systemcore/deploy'] as Set)

        when:
        def script = StorageCheck.buildQueryScript(plan)

        then:
        script.count('df -Pk .') == 1
        script.contains("find '/home/systemcore/it'\\''s here' -maxdepth 1 -type f")
        script.contains("find '/home/systemcore/deploy' -type f")
    }
}
