package com.camcam.detection

/**
 * The 80 COCO classes **in French**, in the order produced by the standard YOLO export.
 * The order is load-bearing (index = class id); only the display strings are translated.
 */
val COCO_LABELS = listOf(
    "personne", "vélo", "voiture", "moto", "avion", "bus", "train", "camion",
    "bateau", "feu de circulation", "bouche d'incendie", "panneau stop", "parcmètre", "banc",
    "oiseau", "chat", "chien", "cheval", "mouton", "vache", "éléphant", "ours", "zèbre",
    "girafe", "sac à dos", "parapluie", "sac à main", "cravate", "valise", "frisbee",
    "skis", "snowboard", "ballon", "cerf-volant", "batte de baseball", "gant de baseball",
    "skateboard", "planche de surf", "raquette de tennis", "bouteille", "verre à vin", "tasse",
    "fourchette", "couteau", "cuillère", "bol", "banane", "pomme", "sandwich", "orange",
    "brocoli", "carotte", "hot-dog", "pizza", "beignet", "gâteau", "chaise", "canapé",
    "plante en pot", "lit", "table", "toilettes", "télévision", "ordinateur portable", "souris",
    "télécommande", "clavier", "téléphone", "micro-ondes", "four", "grille-pain", "évier",
    "réfrigérateur", "livre", "horloge", "vase", "ciseaux", "ours en peluche",
    "sèche-cheveux", "brosse à dents",
)
