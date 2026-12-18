// ===== STAP 1: kies hier je eigen wachtwoord (hetzelfde vul je straks in de app in) =====
const WACHTWOORD = 'kies-hier-een-wachtwoord';
// ========================================================================================

const KOLOMMEN = ['Voornaam', 'Naam', 'GSM', 'Telefoon', 'Email', 'Geboortedatum',
                  'Adres', 'Postcode', 'Gemeente', 'Vrijwilliger', 'ID'];

function blad_() {
  return SpreadsheetApp.getActiveSpreadsheet().getSheets()[0];
}

// Herkent een datum, ook als 'instanceof Date' niet werkt
function isDatum_(v) {
  return v !== null && typeof v === 'object' && typeof v.getTime === 'function';
}

function antwoord_(obj) {
  return ContentService.createTextOutput(JSON.stringify(obj))
    .setMimeType(ContentService.MimeType.JSON);
}

// De app vraagt de lijst op
function doGet(e) {
  if (!e || !e.parameter || e.parameter.key !== WACHTWOORD) {
    return antwoord_({ ok: false, fout: 'Verkeerd wachtwoord' });
  }
  const tz = SpreadsheetApp.getActiveSpreadsheet().getSpreadsheetTimeZone();
  const waarden = blad_().getDataRange().getValues().map(function (rij) {
    return rij.map(function (v) {
      if (isDatum_(v)) return Utilities.formatDate(new Date(v.getTime()), tz, 'yyyy-MM-dd');
      return (v === null || v === undefined) ? '' : String(v);
    });
  });
  return antwoord_({ ok: true, waarden: waarden });
}

// De app stuurt de bijgewerkte lijst
function doPost(e) {
  const lock = LockService.getScriptLock();
  lock.waitLock(20000);
  try {
    const body = JSON.parse(e.postData.contents);
    if (body.key !== WACHTWOORD) {
      return antwoord_({ ok: false, fout: 'Verkeerd wachtwoord' });
    }
    const tz = SpreadsheetApp.getActiveSpreadsheet().getSpreadsheetTimeZone();
    const blad = blad_();
    const rijen = body.rijen;
    const n = KOLOMMEN.length;

    blad.clear();
    blad.getRange(1, 1, 1, n).setValues([KOLOMMEN]).setFontWeight('bold');
    blad.setFrozenRows(1);

    if (rijen.length > 0) {
      blad.getRange(2, 3, rijen.length, 2).setNumberFormat('@');  // GSM, Telefoon als tekst
      blad.getRange(2, 8, rijen.length, 1).setNumberFormat('@');  // Postcode als tekst
      blad.getRange(2, 6, rijen.length, 1).setNumberFormat('dd-mm-yyyy');
      const data = rijen.map(function (r) {
        const kopie = r.slice();
        kopie[5] = r[5] ? Utilities.parseDate(r[5], tz, 'yyyy-MM-dd') : '';
        return kopie;
      });
      blad.getRange(2, 1, data.length, n).setValues(data);
    }
    return antwoord_({ ok: true, aantal: rijen.length });
  } catch (err) {
    return antwoord_({ ok: false, fout: String(err) });
  } finally {
    lock.releaseLock();
  }
}
