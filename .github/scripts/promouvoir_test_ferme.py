"""
Copie la version qui vient d'être envoyée en TEST INTERNE vers le TEST FERMÉ de Google Play.

Pourquoi : le robot envoie chaque version sur la piste « Test interne » (disponible en quelques minutes).
Le fichier ne peut pas être envoyé une deuxième fois sur une autre piste (Google refuse un numéro de version
déjà utilisé) ; on demande donc à Google de « promouvoir » la même version vers le test fermé, sans la renvoyer.

Le script lit la clé du compte de service dans la variable PLAY_JSON (jamais affichée) et le numéro de version
dans app/build.gradle.kts.
"""
import json
import os
import re

import requests
from google.auth.transport.requests import Request
from google.oauth2 import service_account

PACKAGE = "com.svaug.huemusique"
BASE = f"https://androidpublisher.googleapis.com/androidpublisher/v3/applications/{PACKAGE}"
TRACK = "alpha"  # « alpha » est le nom technique du test fermé par défaut

# 1. S'identifier auprès de Google avec le compte de service
creds = service_account.Credentials.from_service_account_info(
    json.loads(os.environ["PLAY_JSON"]),
    scopes=["https://www.googleapis.com/auth/androidpublisher"],
)
creds.refresh(Request())
headers = {"Authorization": "Bearer " + creds.token}

# 2. Quelle version promouvoir ? Celle du projet, donc celle que le robot vient d'envoyer
code = re.search(r"versionCode\s*=\s*(\d+)", open("app/build.gradle.kts", encoding="utf-8").read()).group(1)
notes = open("play-store/whatsnew/whatsnew-fr-FR", encoding="utf-8").read().strip()[:500]

# 3. Ouvrir une « modification » (Google regroupe les changements, puis on valide le tout)
edit = requests.post(BASE + "/edits", headers=headers, timeout=60).json()["id"]

before = requests.get(f"{BASE}/edits/{edit}/tracks/{TRACK}", headers=headers, timeout=60).json()
print("Test fermé AVANT :", [(r.get("versionCodes"), r.get("status")) for r in before.get("releases", [])])

# 4. Dire que le test fermé doit maintenant servir cette version
body = {"track": TRACK, "releases": [{
    "versionCodes": [code], "status": "completed",
    "releaseNotes": [{"language": "fr-FR", "text": notes}],
}]}
r = requests.put(f"{BASE}/edits/{edit}/tracks/{TRACK}", headers=headers, json=body, timeout=60)
print("Mise à jour de la piste :", r.status_code, r.text[:300])
r.raise_for_status()

# 5. Valider
c = requests.post(f"{BASE}/edits/{edit}:commit", headers=headers, timeout=60)
print("Validation :", c.status_code, c.text[:300])
c.raise_for_status()
print(f"Test fermé APRÈS : version n° {code}")
