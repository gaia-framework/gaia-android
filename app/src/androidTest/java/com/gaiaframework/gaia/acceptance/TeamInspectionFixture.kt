package com.gaiaframework.gaia

/** Synthetic retry and two overlapping assignments, with a private field that must never be rendered. */
internal object TeamInspectionFixture {
    private const val START = "2026-01-01T01:00:00Z"
    private const val SUMMARY = """"status":"complete","tasks":3,"accepted":3,"attempts":4"""
    val sample =
        """
        {"version":1,"status":"completed","partial":false,"tools":[],"approvals":[],"children":[],"team":{
        $SUMMARY,"abandoned":0,"retries":1,"dependencies":2,"messages":1,"delivered":1,
        "assignments":["hidden note"],"tree":{"partial":false,"inputTokens":40,"outputTokens":20}}}
        """.trimIndent()

    val page =
        """
        {"conversationId":"chat","turns":[{"runId":"run","status":"completed","createdAt":"$START",
         "model":"Lead model","usage":{},"toolCalls":1,"childRuns":4,"team":{$SUMMARY}}],
         "usage":{},"models":[],"childUsage":{},"toolCalls":1,"childRuns":4,"modelSwitches":0,"partial":false}
        """.trimIndent()

    val firstChild =
        """
        {"runId":"first","status":"completed","createdAt":"$START","completedAt":"2026-01-01T01:00:02Z",
         "model":"Original worker","usage":{},"gaps":[],"timeline":[],"context":{}}
        """.trimIndent()

    private fun node(
        id: String,
        model: String,
        cost: String,
    ) = """
        {"runId":"$id","model":"$model","status":"completed","createdAt":"$START","parentRunId":"run",
         "usage":{"inputTokens":10,"outputTokens":5,"missingTokenReports":0,"unpriced":0,$cost}}
        """.trimIndent()

    private val tree =
        """
        {"nodes":[{"runId":"run","model":"Lead model","status":"completed","createdAt":"$START","usage":{"reportedCostMicroUnits":0}},
        ${node("first", "Original worker", """"reportedCostMicroUnits":6""")},
        ${node("next", "Revised worker", """"estimatedCostMicroUnits":4""")},
        ${node("check", "Verifier", """"reportedCostMicroUnits":3""")},
        ${node("review", "Reviewer", """"reportedCostMicroUnits":2""")}],
        "partial":false,"usage":{"inputTokens":40,"outputTokens":20,"reportedCostMicroUnits":11,"estimatedCostMicroUnits":4,
        "missingTokenReports":0,"unpriced":0}}
        """.trimIndent()

    val parent =
        """
        {"runId":"run","status":"completed","createdAt":"$START","completedAt":"2026-01-01T01:00:16Z","model":"Lead model",
        "usage":{"reportedCostMicroUnits":0},"gaps":[],"timeline":[],"context":{},"tree":$tree,
        "team":{$SUMMARY,"partial":false,"startedAt":"$START","finishedAt":"2026-01-01T01:00:15Z","peakConcurrentAttempts":2,
        "allowances":[{"resource":"requests","limit":20,"used":4,"remaining":16}],
        "assignments":[
         {"key":"draft","role":"Writer","state":"accepted","dependsOn":[],"attempts":[
          {"attempt":1,"childRunId":"first","worker":1,"role":"Writer","status":"completed",
           "admittedAt":"$START","completedAt":"2026-01-01T01:00:02Z",
           "decision":"revise","decidedAt":"2026-01-01T01:00:03Z","revisionRequested":false,"reviewWaitMs":1000,"approvalWaitMs":900},
          {"attempt":2,"childRunId":"next","worker":1,"role":"Writer","status":"completed",
           "admittedAt":"2026-01-01T01:00:04Z","completedAt":"2026-01-01T01:00:08Z",
           "decision":"accept","decidedAt":"2026-01-01T01:00:09Z","revisionRequested":true}]},
         {"key":"check","role":"Verifier","state":"accepted","dependsOn":[],"attempts":[
          {"attempt":1,"childRunId":"check","status":"completed","admittedAt":"2026-01-01T01:00:01Z",
           "completedAt":"2026-01-01T01:00:08Z","decision":"accept","revisionRequested":false}]},
         {"key":"review","role":"Reviewer","state":"accepted","dependsOn":["draft","check"],"dependencyWaitMs":9000,
          "reviews":[
           {"decision":"block","decidedAt":"2026-01-01T01:00:09.100Z","actor":"user"},
           {"decision":"block","decidedAt":"2026-01-01T01:00:14.100Z","actor":"lead","attempt":1},
           {"decision":"accept","decidedAt":"2026-01-01T01:00:14.500Z","actor":"user","attempt":1}
          ],"attempts":[
          {"attempt":1,"childRunId":"review","status":"completed","admittedAt":"2026-01-01T01:00:10Z",
           "completedAt":"2026-01-01T01:00:14Z","decision":"accept","revisionRequested":false}]}],
        "messages":[{"senderRunId":"next","recipientRunId":"check","status":"retrieved","queuedAt":"2026-01-01T01:00:06Z",
        "retrievedAt":"2026-01-01T01:00:07Z","text":"hidden note"}]}}
        """.trimIndent()
}
