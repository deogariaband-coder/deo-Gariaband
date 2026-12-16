const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";

const ADMIN_UID = "admin_001";
const PRINCIPAL_A_UID = "principal_a";
const VT_A_IT_UID = "vt_a_it";
const VT_A_AUTO_UID = "vt_a_auto";
const PRINCIPAL_B_UID = "principal_b";
const ROGUE_UID = "rogue_user";

const UDISE_A = "22010100101";
const UDISE_B = "22010100999";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastDate(msOffset = 2000) {
  return new Date(Date.now() - msOffset);
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

async function seedUsersAndBindings() {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    const db = context.firestore();
    const t = pastDate(10000);
    await db.collection("users").doc(ADMIN_UID).set({
      uid: ADMIN_UID,
      email: "deogariaband@gmail.com",
      displayName: "District Coordinator",
      mobile: "9876543210",
      role: "DISTRICT_ADMIN",
      udiseCode: "",
      tradeId: "",
      active: true,
      createdAt: t,
      updatedAt: t,
    });
    await db.collection("users").doc(PRINCIPAL_A_UID).set({
      uid: PRINCIPAL_A_UID,
      email: "principal.a@school.edu.in",
      displayName: "Principal School A",
      mobile: "9111111111",
      role: "PRINCIPAL",
      udiseCode: UDISE_A,
      tradeId: "",
      schoolName: "Govt HSS Model A",
      bindingId: `${UDISE_A}_9111111111`,
      active: true,
      createdAt: t,
      updatedAt: t,
    });
    await db.collection("users").doc(VT_A_IT_UID).set({
      uid: VT_A_IT_UID,
      email: "vt.it.a@school.edu.in",
      displayName: "VT IT School A",
      mobile: "9222222222",
      role: "VT",
      udiseCode: UDISE_A,
      tradeId: "IT",
      schoolName: "Govt HSS Model A",
      tradeName: "IT / ITes",
      bindingId: `${UDISE_A}_9222222222`,
      active: true,
      createdAt: t,
      updatedAt: t,
    });
    await db.collection("users").doc(VT_A_AUTO_UID).set({
      uid: VT_A_AUTO_UID,
      email: "vt.auto.a@school.edu.in",
      displayName: "VT Auto School A",
      mobile: "9333333333",
      role: "VT",
      udiseCode: UDISE_A,
      tradeId: "AUTOMOBILE",
      schoolName: "Govt HSS Model A",
      tradeName: "Automobile",
      bindingId: `${UDISE_A}_9333333333`,
      active: true,
      createdAt: t,
      updatedAt: t,
    });
    await db.collection("users").doc(PRINCIPAL_B_UID).set({
      uid: PRINCIPAL_B_UID,
      email: "principal.b@school.edu.in",
      displayName: "Principal School B",
      mobile: "9444444444",
      role: "PRINCIPAL",
      udiseCode: UDISE_B,
      tradeId: "",
      schoolName: "Govt HSS Model B",
      bindingId: `${UDISE_B}_9444444444`,
      active: true,
      createdAt: t,
      updatedAt: t,
    });
  });
}

test("Unauthenticated requests are denied across all collections", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauth.collection("schools").get());
  await assertFails(unauth.collection("students").get());
  await assertFails(unauth.collection("vts").get());
  await assertFails(unauth.collection("grants").get());
  await assertFails(unauth.collection("circulars").get());
});

test("Privilege escalation & role spoofing are blocked", async () => {
  await seedUsersAndBindings();
  const rogueDb = testEnv.authenticatedContext(ROGUE_UID, {
    email: "rogue@gmail.com",
    email_verified: true,
  }).firestore();
  const t = pastDate();

  // Rogue cannot self-assign DISTRICT_ADMIN
  await assertFails(
    rogueDb.collection("users").doc(ROGUE_UID).set({
      uid: ROGUE_UID,
      email: "rogue@gmail.com",
      displayName: "Rogue",
      mobile: "9000000000",
      role: "DISTRICT_ADMIN",
      udiseCode: "",
      tradeId: "",
      active: true,
      createdAt: t,
      updatedAt: t,
    })
  );

  // Spoofed email with email_verified: false cannot self-assign DISTRICT_ADMIN
  const spoofDb = testEnv.authenticatedContext("spoof_uid", {
    email: "deogariaband@gmail.com",
    email_verified: false,
  }).firestore();
  await assertFails(
    spoofDb.collection("users").doc("spoof_uid").set({
      uid: "spoof_uid",
      email: "deogariaband@gmail.com",
      displayName: "Spoof",
      mobile: "9000000001",
      role: "DISTRICT_ADMIN",
      udiseCode: "",
      tradeId: "",
      active: true,
      createdAt: t,
      updatedAt: t,
    })
  );

  // Bootstrapped admin with verified email succeeds
  const adminDb = testEnv.authenticatedContext("boot_admin", {
    email: "deogariaband@gmail.com",
    email_verified: true,
  }).firestore();
  await assertSucceeds(
    adminDb.collection("users").doc("boot_admin").set({
      uid: "boot_admin",
      email: "deogariaband@gmail.com",
      displayName: "DEO Gariaband",
      mobile: "9876543210",
      role: "DISTRICT_ADMIN",
      udiseCode: "",
      tradeId: "",
      active: true,
      createdAt: t,
      updatedAt: t,
    })
  );
});

test("School & Trade RBAC: Admin full CRUD; Principal updates lab/coords only; VT read-only own school", async () => {
  await seedUsersAndBindings();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: "deogariaband@gmail.com",
    email_verified: true,
  }).firestore();
  const principalADb = testEnv.authenticatedContext(PRINCIPAL_A_UID).firestore();
  const principalBDb = testEnv.authenticatedContext(PRINCIPAL_B_UID).firestore();
  const vtItDb = testEnv.authenticatedContext(VT_A_IT_UID).firestore();
  const t = pastDate();

  await assertSucceeds(
    adminDb.collection("schools").doc(UDISE_A).set({
      udiseCode: UDISE_A,
      schoolName: "Govt HSS Model A",
      blockName: "Block A",
      districtName: "Gariaband",
      principalName: "Dr. Sharma",
      principalMobile: "9111111111",
      trade1Id: "IT",
      trade1Name: "IT / ITes",
      trade2Id: "AUTOMOBILE",
      trade2Name: "Automobile",
      labStatus: "UNDER_SETUP",
      latitude: 20.635,
      longitude: 82.061,
      totalSanctionedSeats: 120,
      updatedBy: ADMIN_UID,
      createdAt: t,
      updatedAt: t,
    })
  );

  // Principal A can read own school and update labStatus/coords
  await assertSucceeds(principalADb.collection("schools").where("udiseCode", "==", UDISE_A).get());
  await assertSucceeds(
    principalADb.collection("schools").doc(UDISE_A).update({
      labStatus: "READY",
      latitude: 20.636,
      longitude: 82.062,
      updatedBy: PRINCIPAL_A_UID,
      updatedAt: pastDate(500),
    })
  );

  // Principal A CANNOT change trade1Id or principalName
  await assertFails(
    principalADb.collection("schools").doc(UDISE_A).update({
      trade1Id: "RETAIL",
      updatedBy: PRINCIPAL_A_UID,
      updatedAt: pastDate(400),
    })
  );

  // Principal B CANNOT read School A
  await assertFails(principalBDb.collection("schools").doc(UDISE_A).get());
  await assertFails(principalBDb.collection("schools").where("udiseCode", "==", UDISE_A).get());

  // VT IT can read School A, cannot update it
  await assertSucceeds(vtItDb.collection("schools").where("udiseCode", "==", UDISE_A).get());
  await assertFails(
    vtItDb.collection("schools").doc(UDISE_A).update({
      labStatus: "MAINTENANCE",
      updatedBy: VT_A_IT_UID,
      updatedAt: pastDate(300),
    })
  );
});

test("Strict Trade-level Isolation: VT IT cannot read or write VT Auto students/assessments/equipment", async () => {
  await seedUsersAndBindings();
  const vtItDb = testEnv.authenticatedContext(VT_A_IT_UID).firestore();
  const vtAutoDb = testEnv.authenticatedContext(VT_A_AUTO_UID).firestore();
  const principalADb = testEnv.authenticatedContext(PRINCIPAL_A_UID).firestore();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: "deogariaband@gmail.com",
    email_verified: true,
  }).firestore();
  const t = pastDate();

  // VT IT enrolls a student in IT
  await assertSucceeds(
    vtItDb.collection("students").doc("stu_it_1").set({
      udiseCode: UDISE_A,
      schoolName: "Govt HSS Model A",
      tradeId: "IT",
      tradeName: "IT / ITes",
      rollNumber: "IT-01",
      name: "Aarav Verma",
      fatherName: "Ramesh Verma",
      gender: "MALE",
      category: "OBC",
      studentClass: "10",
      academicYear: "2026-27",
      status: "ENROLLED",
      daysPresent: 20,
      totalWorkingDays: 22,
      updatedBy: VT_A_IT_UID,
      createdAt: t,
      updatedAt: t,
    })
  );

  // VT IT CANNOT enroll a student into AUTOMOBILE trade
  await assertFails(
    vtItDb.collection("students").doc("stu_auto_hack").set({
      udiseCode: UDISE_A,
      schoolName: "Govt HSS Model A",
      tradeId: "AUTOMOBILE",
      tradeName: "Automobile",
      rollNumber: "AU-99",
      name: "Unauthorized",
      fatherName: "Test",
      gender: "MALE",
      category: "GEN",
      studentClass: "10",
      academicYear: "2026-27",
      status: "ENROLLED",
      daysPresent: 0,
      totalWorkingDays: 0,
      updatedBy: VT_A_IT_UID,
      createdAt: t,
      updatedAt: t,
    })
  );

  // VT Auto CANNOT read IT student or list IT students
  await assertFails(vtAutoDb.collection("students").doc("stu_it_1").get());
  await assertFails(
    vtAutoDb.collection("students").where("udiseCode", "==", UDISE_A).where("tradeId", "==", "IT").get()
  );
  // VT Auto unfiltered list (missing tradeId) MUST FAIL
  await assertFails(vtAutoDb.collection("students").where("udiseCode", "==", UDISE_A).get());

  // VT IT scoped list succeeds
  await assertSucceeds(
    vtItDb.collection("students").where("udiseCode", "==", UDISE_A).where("tradeId", "==", "IT").get()
  );

  // Principal A can read both trades in School A, but cannot create/modify students
  await assertSucceeds(principalADb.collection("students").where("udiseCode", "==", UDISE_A).get());
  await assertFails(
    principalADb.collection("students").doc("stu_it_1").update({
      status: "DROPPED_OUT",
      updatedBy: PRINCIPAL_A_UID,
      updatedAt: pastDate(500),
    })
  );

  // Admin can list district-wide
  await assertSucceeds(adminDb.collection("students").get());
});

test("Two-Step Expense Approval & Grant Protection", async () => {
  await seedUsersAndBindings();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: "deogariaband@gmail.com",
    email_verified: true,
  }).firestore();
  const principalADb = testEnv.authenticatedContext(PRINCIPAL_A_UID).firestore();
  const vtItDb = testEnv.authenticatedContext(VT_A_IT_UID).firestore();
  const t = pastDate();

  // Only Admin can allocate grants
  await assertFails(
    principalADb.collection("grants").doc("g1").set({
      udiseCode: UDISE_A,
      schoolName: "Govt HSS Model A",
      financialYear: "2026-27",
      head: "RAW_MATERIAL",
      sanctionedAmount: 50000,
      spentAmount: 0,
      updatedBy: PRINCIPAL_A_UID,
      createdAt: t,
      updatedAt: t,
    })
  );
  await assertSucceeds(
    adminDb.collection("grants").doc("g1").set({
      udiseCode: UDISE_A,
      schoolName: "Govt HSS Model A",
      financialYear: "2026-27",
      head: "RAW_MATERIAL",
      sanctionedAmount: 50000,
      spentAmount: 0,
      updatedBy: ADMIN_UID,
      createdAt: t,
      updatedAt: t,
    })
  );

  // VT submits expense with PENDING status (cannot self-verify)
  await assertFails(
    vtItDb.collection("expenses").doc("exp_bad").set({
      udiseCode: UDISE_A,
      schoolName: "Govt HSS Model A",
      tradeId: "IT",
      grantId: "g1",
      head: "RAW_MATERIAL",
      invoiceNumber: "INV-01",
      vendorName: "Tech Supplies",
      amount: 4500,
      billDate: "2026-12-10",
      description: "LAN cables & crimping tools",
      approvalStatus: "VERIFIED",
      updatedBy: VT_A_IT_UID,
      createdAt: t,
      updatedAt: t,
    })
  );

  await assertSucceeds(
    vtItDb.collection("expenses").doc("exp_1").set({
      udiseCode: UDISE_A,
      schoolName: "Govt HSS Model A",
      tradeId: "IT",
      grantId: "g1",
      head: "RAW_MATERIAL",
      invoiceNumber: "INV-01",
      vendorName: "Tech Supplies",
      amount: 4500,
      billDate: "2026-12-10",
      description: "LAN cables & crimping tools",
      approvalStatus: "PENDING",
      updatedBy: VT_A_IT_UID,
      createdAt: t,
      updatedAt: t,
    })
  );

  // Principal forwards to PRINCIPAL_APPROVED (cannot jump to VERIFIED)
  await assertFails(
    principalADb.collection("expenses").doc("exp_1").update({
      approvalStatus: "VERIFIED",
      updatedBy: PRINCIPAL_A_UID,
      updatedAt: pastDate(500),
    })
  );
  await assertSucceeds(
    principalADb.collection("expenses").doc("exp_1").update({
      approvalStatus: "PRINCIPAL_APPROVED",
      remarks: "Verified physical voucher",
      updatedBy: PRINCIPAL_A_UID,
      updatedAt: pastDate(500),
    })
  );

  // Admin completes final VERIFIED step
  await assertSucceeds(
    adminDb.collection("expenses").doc("exp_1").update({
      approvalStatus: "VERIFIED",
      remarks: "Approved for reimbursement",
      updatedBy: ADMIN_UID,
      updatedAt: pastDate(300),
    })
  );
});

test("Circulars query alignment and Ticket threads work per scope", async () => {
  await seedUsersAndBindings();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: "deogariaband@gmail.com",
    email_verified: true,
  }).firestore();
  const principalADb = testEnv.authenticatedContext(PRINCIPAL_A_UID).firestore();
  const vtItDb = testEnv.authenticatedContext(VT_A_IT_UID).firestore();
  const t = pastDate();

  await assertSucceeds(
    adminDb.collection("circulars").doc("circ_1").set({
      title: "Q3 Practical Exam Schedule",
      description: "Submit lab readiness checklist",
      targetUdise: "ALL",
      targetTrade: "ALL",
      deadline: "2026-12-25",
      responsePrompt: "Confirm lab readiness & batch size",
      status: "ACTIVE",
      publishedBy: ADMIN_UID,
      updatedBy: ADMIN_UID,
      createdAt: t,
      updatedAt: t,
    })
  );

  // Principal & VT query with targetUdise in ['ALL', udiseCode]
  await assertSucceeds(
    principalADb.collection("circulars").where("targetUdise", "in", ["ALL", UDISE_A]).get()
  );
  await assertSucceeds(
    vtItDb.collection("circulars").where("targetUdise", "in", ["ALL", UDISE_A]).get()
  );
  // Unfiltered circulars query fails for non-admin
  await assertFails(vtItDb.collection("circulars").get());

  // VT raises a ticket and adds a message
  await assertSucceeds(
    vtItDb.collection("tickets").doc("tkt_1").set({
      udiseCode: UDISE_A,
      schoolName: "Govt HSS Model A",
      tradeId: "IT",
      raisedByUid: VT_A_IT_UID,
      raisedByName: "VT IT School A",
      raisedByRole: "VT",
      category: "LAB_ISSUE",
      subject: "Switch power adapter faulty",
      description: "Need replacement for 24-port lab switch",
      status: "OPEN",
      messageCount: 1,
      updatedBy: VT_A_IT_UID,
      createdAt: t,
      updatedAt: t,
    })
  );
  await assertSucceeds(
    vtItDb.collection("tickets").doc("tkt_1").collection("messages").doc("m1").set({
      ticketId: "tkt_1",
      udiseCode: UDISE_A,
      tradeId: "IT",
      senderUid: VT_A_IT_UID,
      senderName: "VT IT School A",
      senderRole: "VT",
      message: "Attached equipment asset ID IT-SW-02.",
      createdAt: t,
    })
  );
  await assertSucceeds(
    vtItDb.collection("tickets").doc("tkt_1").collection("messages")
      .where("udiseCode", "==", UDISE_A)
      .where("tradeId", "==", "IT")
      .get()
  );
});
