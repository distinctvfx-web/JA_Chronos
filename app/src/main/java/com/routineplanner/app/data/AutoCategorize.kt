package com.routineplanner.app.data

/**
 * Mode-aware auto-categorisation. Each to-do tab chooses a mode:
 *   - NONE      → no auto-tagging.
 *   - GENERIC   → the general life-admin categoriser (Car, Bills, Work, …).
 *   - GROCERIES → supermarket-section categoriser (Fresh Produce, Frozen, …).
 *
 * Entry point: [suggestLabel] returns a tag LABEL (or null). The repository then
 * resolves that label to a tag id, creating the tag on first use.
 *
 * Detection notes:
 *  - Matching is case-insensitive and word-aware (so "oil" won't match "boil").
 *  - For groceries, MODIFIERS matter: "frozen berries" → Frozen even though
 *    "berries" alone → Fresh Produce. Modifier rules are checked first.
 *  - Brand names (NZ/AU) are mapped directly, including common variations.
 */
object AutoCategorize {

    enum class Mode { NONE, GENERIC, GROCERIES;
        companion object {
            fun from(name: String?): Mode = entries.firstOrNull { it.name == name } ?: GENERIC
        }
    }

    /** All grocery section labels, IN SHOPPING (aisle) ORDER. The index here is
     *  used as the tag sort order so a Groceries list groups in this sequence. */
    val GROCERY_LABELS = listOf(
        "Fresh Produce", "Breakfast", "Canned & Packaged", "Pasta & Sauces",
        "Meat & Seafood", "Health & Beauty", "Baby", "Pet", "Household",
        "Snacks", "Frozen", "Chiller", "Baking", "Dried & Oils", "International",
        "Chips & Drinks", "Bakery", "Bulk Bins", "Alcohol"
    )

    /** Display/sort rank for a grocery label (aisle order); non-grocery → large. */
    fun groceryRank(label: String): Int {
        val i = GROCERY_LABELS.indexOf(label)
        return if (i >= 0) i else 999
    }

    fun suggestLabel(title: String, mode: Mode): String? = when (mode) {
        Mode.NONE -> null
        Mode.GENERIC -> Generic.suggest(title)
        Mode.GROCERIES -> Groceries.suggest(title)
    }

    // ─────────────────────────────────────────────────────────────────────────
    //  Shared word-matching helpers
    // ─────────────────────────────────────────────────────────────────────────

    /** Word-ish containment: whole-word for single words, substring for phrases. */
    fun containsWord(haystack: String, keyword: String): Boolean {
        if (keyword.contains(' ')) return haystack.contains(keyword)
        var from = 0
        while (true) {
            val idx = haystack.indexOf(keyword, from)
            if (idx < 0) return false
            val before = if (idx == 0) ' ' else haystack[idx - 1]
            val afterIdx = idx + keyword.length
            val after = if (afterIdx >= haystack.length) ' ' else haystack[afterIdx]
            // Allow a trailing 's' (simple plural) to still count as a word end.
            val afterOk = !after.isLetterOrDigit() || after == 's'
            if (!before.isLetterOrDigit() && afterOk) return true
            from = idx + 1
        }
    }

    private fun anyWord(haystack: String, keywords: List<String>): Boolean =
        keywords.any { containsWord(haystack, it) }

    // ─────────────────────────────────────────────────────────────────────────
    //  GENERIC — life-admin categoriser (beefed-up version of the old AutoTag)
    // ─────────────────────────────────────────────────────────────────────────

    object Generic {
        data class Rule(val tagLabel: String, val keywords: List<String>)

        // First match wins — most specific first.
        val rules: List<Rule> = listOf(
            // Store/supermarket trips first, so "pak n save" never hits Finance's "save".
            Rule("Errands", listOf("pak n save", "paknsave", "new world", "countdown", "woolworths",
                "op shop", "bunnings", "mitre 10", "mitre10", "briscoes", "kmart", "warehouse")),
            Rule("Car", listOf("wof", "rego", "warrant", "warrant of fitness", "car", "cars", "vehicle",
                "tyre", "tyres", "tire", "tires", "registration", "mot", "petrol", "diesel", "fuel",
                "gas station", "oil change", "service car", "car service", "mechanic", "carwash",
                "car wash", "panelbeater", "wheel", "battery", "wiper", "windscreen", "ev charge")),
            Rule("Bills", listOf("pay", "bill", "bills", "invoice", "rent", "mortgage", "subscription",
                "premium", "due", "electricity", "power bill", "water bill", "internet bill",
                "phone bill", "insurance", "rates", "levy", "direct debit", "top up", "topup")),
            Rule("Finance", listOf("budget", "tax", "taxes", "ird", "bank", "savings", "save", "invest",
                "investment", "transfer", "salary", "payday", "kiwisaver", "super", "accountant",
                "refund", "loan", "interest", "shares", "crypto", "statement", "balance")),
            // Laundry "cycle" phrases must beat Cardio's "cycle"/"cycling".
            Rule("Chores", listOf("cycle washing", "washing cycle", "wash cycle", "spin cycle",
                "laundry cycle", "washing machine")),
            Rule("Strength", listOf("gym", "weight", "weights", "full body", "lift", "lifting", "strength",
                "squat", "squats", "deadlift", "bench", "push day", "pull day", "leg day", "workout",
                "dumbbell", "barbell", "pilates", "core", "abs", "curls", "reps",
                // "set"/"press" alone matched things like "set up cameras" and
                // "press release" — require an unambiguous phrase instead.
                "bench press", "shoulder press", "leg press", "sets of")),
            Rule("Cardio", listOf("run", "running", "jog", "jogging", "bike", "biking", "cycle", "cycling",
                "swim", "swimming", "cardio", "hike", "hiking", "row", "rowing", "elliptical", "treadmill",
                "sprint", "marathon", "5k", "10k", "spin class", "walk", "walking", "steps")),
            Rule("Meals", listOf("breakfast", "lunch", "dinner", "cook", "cooking", "meal", "meal prep",
                "recipe", "bake", "baking", "supper", "brunch", "prep food", "leftovers", "takeaway",
                "order food", "marinate", "defrost dinner")),
            Rule("Chores", listOf("dishes", "dishwasher", "tidy", "tidying", "clean", "cleaning", "laundry",
                "vacuum", "vacuuming", "mop", "mopping", "dust", "dusting", "trash", "rubbish", "bins",
                "chore", "chores", "wash", "washing", "fold", "iron", "ironing", "sweep", "make bed",
                "declutter", "change sheets", "scrub", "wipe", "hang washing", "hang out washing",
                "recycling", "compost", "water plants", "wheelie bin", "bins out")),
            Rule("House", listOf("repair", "fix", "garden", "gardening", "lawn", "mow", "mowing", "plumber",
                "electrician", "diy", "paint", "painting", "house", "renovate", "assemble", "hang",
                "leak", "light bulb", "lightbulb", "weed", "prune", "fence", "gutter", "handyman",
                "smoke alarm", "water filter", "waterblast", "water blast")),
            Rule("Health", listOf("doctor", "dr ", "dentist", "appointment", "appt", "medication", "meds",
                "pharmacy", "chemist", "therapy", "therapist", "checkup", "check-up", "vaccine",
                "vaccination", "physio", "optometrist", "blood test", "prescription", "gp", "specialist",
                "scan", "x-ray", "smear", "counselling", "counseling", "vicks", "panadol", "cold and flu")),
            Rule("Work", listOf("meeting", "meet", "email", "emails", "report", "deadline", "project",
                "standup", "stand-up", "client", "presentation", "work", "interview", "call", "zoom",
                "teams", "1:1", "review", "sprint planning", "demo", "slides", "deck", "ticket",
                "pr ", "merge", "deploy", "boss", "manager", "invoice client")),
            Rule("Social", listOf("birthday", "party", "drinks", "catch up", "catchup", "coffee with",
                "wedding", "date night", "hangout", "hang out", "visit", "dinner with", "lunch with",
                "see ", "anniversary", "bbq", "gathering", "reunion", "celebrate", "rsvp", "birthday cards",
                "greeting card", "card for")),
            Rule("Errands", listOf("post", "post office", "pick up", "pickup", "drop off", "dropoff",
                "errand", "errands", "shop", "shopping", "collect", "return", "buy", "mall", "courier",
                "parcel", "library", "bank visit", "warehouse", "kmart", "post shop", "click and collect",
                "op shop", "donations", "bunnings", "mitre 10", "mitre10", "briscoes",
                "pak n save", "paknsave", "new world", "countdown", "woolworths")),
            Rule("Hobbies", listOf("cards", "board game", "boardgame", "puzzle", "lego", "model",
                "painting hobby", "knitting", "craft", "crafting", "guitar", "piano", "music practice",
                "gaming", "video game", "chess", "hobby", "collection", "trading cards", "tcg",
                "magic the gathering", "pokemon cards", "warhammer", "miniatures", "drawing", "sketch")),
            Rule("Personal", listOf("haircut", "hair", "read", "reading", "journal", "journaling",
                "meditate", "meditation", "self care", "self-care", "personal", "nails", "skincare",
                "relax", "study", "studying", "course", "practice", "groom", "shave",
                // Morning-routine personal care.
                "coffee", "shower", "beard", "trim beard", "beard trim", "brush teeth",
                "moisturise", "moisturize", "deodorant")),
        )

        fun suggest(title: String): String? {
            val t = " " + title.lowercase().trim() + " "
            for (rule in rules) if (anyWord(t, rule.keywords)) return rule.tagLabel
            return null
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    //  GROCERIES — supermarket-section categoriser (NZ/AU oriented)
    // ─────────────────────────────────────────────────────────────────────────

    object Groceries {
        data class Rule(val tagLabel: String, val keywords: List<String>)

        /** HIGH-PRIORITY overrides, checked first. Specific multi-word phrases that
         *  must beat a broad single-word match later (e.g. "baked beans" → Canned
         *  even though "beans" alone → Fresh Produce; "roast veges" → Produce even
         *  though "roast" → Meat). Also handles frozen/tinned modifiers. */
        private val overrideRules: List<Rule> = listOf(
            // Frozen modifier wins over the base food.
            Rule("Frozen", listOf("frozen", "ice cream", "icecream", "ice block", "iceblock", "gelato",
                "fish fingers", "frozen pizza", "frozen meal", "sorbet", "ice pop", "frozen yoghurt")),
            // Cereal "rice" products → Breakfast BEFORE the generic "rice" → Pasta.
            Rule("Breakfast", listOf("rice bubbles", "ricies", "rice bubble")),
            // Dried snacks (banana chips, veg chips) and dried goods → Dried & Oils,
            // BEFORE "banana" → Produce or "chips" → Chips & Drinks.
            Rule("Dried & Oils", listOf("banana chips", "apple chips", "kumara chips", "veggie chips",
                "vege chips", "dried banana", "dried mango", "dried apricots", "dried apricot",
                "dried fruit", "sundried", "sun dried", "sun-dried")),
            // Tinned/canned specifics (baked beans!) before produce/other.
            Rule("Canned & Packaged", listOf("baked beans", "canned", "tinned", "tin of", "can of",
                "spaghetti can", "tinned tomatoes", "canned tomatoes", "chopped tomatoes", "tomato paste",
                "coconut cream", "coconut milk", "chickpeas", "kidney beans", "black beans", "soup",
                "tinned fish", "canned fish", "tuna", "salmon can", "sardines", "creamed corn", "beetroot",
                "baked bean", "tinned lentils", "canned lentils")),
            // Vegetable overrides "roast" so "roast veges" is Produce, not Meat.
            Rule("Fresh Produce", listOf("roast veges", "roast vege", "roast vegetables", "roast veg",
                "salad veg", "stir fry veg", "stir-fry veg")),
            // Meat specifics (so "stewing meat", "roast" cuts land in Meat).
            Rule("Meat & Seafood", listOf("stewing meat", "stewing steak", "casserole steak", "roast beef",
                "roast lamb", "roast pork", "roast chicken", "pork roast", "lamb roast", "beef roast")),
            // Deli meats → Chiller (cold case), before the broad Meat rule.
            Rule("Chiller", listOf("salami", "ham", "sliced ham", "shaved ham", "deli meat", "prosciutto",
                "pepperoni", "chorizo", "luncheon", "pastrami", "kransky", "cabanossi", "streaky bacon",
                "bacon", "smallgoods")),
            // Mustard (all kinds) → Pasta & Sauces. Stock → Dried & Oils. Lentils
            // (dry) → Dried & Oils. These beat broad Baking/Produce matches.
            Rule("Pasta & Sauces", listOf("mustard", "dijon", "wholegrain mustard", "english mustard",
                "american mustard", "hot english")),
            Rule("Dried & Oils", listOf("stock", "stock cubes", "chicken stock", "beef stock", "vege stock",
                "vegetable stock", "lamb stock", "fish stock", "stock powder", "lentils", "red lentils",
                "split peas", "dried beans", "dried chickpeas")),
            // "sushi rice" is rice → Pasta & Sauces (rice overrules sushi → International).
            Rule("Pasta & Sauces", listOf("sushi rice", "rice", "basmati", "jasmine rice", "arborio",
                "worcestershire", "worcestershire sauce", "soy sauce", "fish sauce", "oyster sauce",
                "hoisin", "rice noodles")),
            // Spice powders beat the fresh-produce word ("garlic" → Produce would
            // otherwise catch "garlic powder").
            Rule("Dried & Oils", listOf("garlic powder", "onion powder", "ginger powder",
                "garlic salt", "onion flakes", "garlic granules")),
            // Dried seeds → Dried & Oils (before "pumpkin"/"sunflower" hit Produce).
            Rule("Dried & Oils", listOf("chia seeds", "chia", "sunflower seeds", "pumpkin seeds",
                "sesame seeds", "poppy seeds", "hemp seeds", "linseed", "flaxseed", "flax seed",
                "seeds", "lsa")),
            // Brushes differ by use: cleaning brushes are Household, personal-care
            // brushes are Health & Beauty ("toothbrush" is already H&B below).
            Rule("Household", listOf("bottle brush", "dish brush", "toilet brush", "scrubbing brush",
                "broom", "dustpan", "mop", "scourer", "steel wool")),
            Rule("Health & Beauty", listOf("hairbrush", "hair brush", "toothbrush", "comb")),
            // "tip top bread" is Bakery; bare "tip top" (below) is ice cream.
            Rule("Bakery", listOf("tip top bread")),
            // Personal-care creams/medicinal beat the Chiller "cream" match.
            Rule("Health & Beauty", listOf("shaving cream", "shave cream", "sensitive shaving",
                "hand cream", "face cream", "moisturising cream", "antiseptic cream", "nappy cream",
                "vicks", "vaporub", "vapour rub", "cold and flu", "lozenges", "cough")),
            // "salsa chips" / "corn chips" are chips (snacks aisle), not International salsa.
            Rule("Chips & Drinks", listOf("salsa chips", "salsa corn chips", "corn chips")),
            Rule("Snacks", listOf("protein bar", "snack bar")),
        )

        // Section → keyword/brand list. First match wins, so specific sections come
        // before broad ones. Order is detection priority, NOT display order.
        private val rules: List<Rule> = listOf(
            // ── Breakfast (incl. coffee/tea, oats/porridge, non-standard milks) ──
            Rule("Breakfast", listOf("weetbix", "weet-bix", "weet bix", "cereal", "cornflakes",
                "corn flakes", "muesli", "granola", "porridge", "oats", "rolled oats", "quick oats",
                "quick cook oats", "oat", "ricies", "rice bubbles", "nutrigrain", "nutri-grain",
                "special k", "milo", "honey", "jam", "marmalade", "peanut butter", "nutella", "spread",
                "vegemite", "marmite", "pancake mix", "maple syrup", "breakfast", "sanitarium", "hubbards", "craigs", "craig's", "barkers", "barker's",
                // coffee / tea live near breakfast
                "coffee", "instant coffee", "ground coffee", "nescafe", "plunger coffee", "tea",
                "tea bags", "teabags", "twinings", "drinking chocolate", "hot chocolate",
                // non-standard / long-life milks → breakfast aisle, NOT chiller
                "oat milk", "almond milk", "soy milk", "coconut milk drink", "rice milk", "coffee milk",
                "long life milk", "uht milk", "lactose free milk", "a2 milk")),

            // ── Pasta & Sauces (own section) ──
            Rule("Pasta & Sauces", listOf("pasta", "spaghetti", "penne", "macaroni", "fettuccine",
                "lasagne", "lasagna", "noodles", "two minute noodles", "2 minute noodles", "instant noodles",
                "maggi", "pasta sauce", "passata", "bolognese", "carbonara", "tomato sauce", "ketchup",
                "bbq sauce", "soy sauce", "sweet chilli", "worcestershire", "sauce", "gravy", "pesto",
                "marinara", "ragu", "dolmio", "leggos", "leggo's", "raguletto")),

            // ── Meat & Seafood (fresh/raw; deli meats handled by Chiller override) ──
            Rule("Meat & Seafood", listOf("chicken", "chicken breast", "thighs", "drumstick", "mince",
                "beef", "steak", "pork", "lamb", "sausage", "sausages",
                "fish", "salmon", "prawns", "shrimp", "mussels", "fillet", "schnitzel", "meat",
                "ribs", "chop", "chops", "venison", "turkey", "meatballs", "wings",
                "tegel", "waitoa", "hellers", "heller's")),

            // ── Fresh Produce ──
            Rule("Fresh Produce", listOf("apple", "apples", "banana", "bananas", "orange", "oranges",
                "berries", "strawberries", "blueberries", "raspberries", "grapes", "kiwifruit", "lemon",
                "lime", "mango", "avocado", "avo", "pear", "peach", "plum", "melon", "watermelon",
                "pineapple", "tomato", "tomatoes", "potato", "potatoes", "kumara", "onion", "onions",
                "garlic", "ginger", "carrot", "carrots", "broccoli", "cauliflower", "lettuce", "spinach",
                "kale", "cucumber", "capsicum", "courgette", "zucchini", "pumpkin", "mushroom",
                "mushrooms", "celery", "cabbage", "beans", "peas", "corn", "herbs", "coriander",
                "parsley", "basil", "mint", "salad", "fruit", "vegetable", "vegetables", "veggies",
                "veges", "vege", "leek", "spring onion", "beetroot fresh", "radish", "asparagus")),

            // ── Chiller (ONLY standard milks + dairy now) ──
            Rule("Chiller", listOf("milk", "trim milk", "blue milk", "green milk", "light blue milk",
                "standard milk", "calci", "anchor", "meadow fresh", "cheese", "tasty cheese", "edam",
                "colby", "mozzarella", "parmesan", "feta", "halloumi", "cream cheese", "philadelphia",
                "butter", "mainland", "yoghurt", "yogurt", "yoplait", "easiyo", "cream", "sour cream",
                "margarine", "olivani", "flora", "eggs", "dozen eggs", "hummus", "dip", "tofu",
                "fresh pasta", "gnocchi", "custard", "kefir", "kombucha", "sauerkraut",
                "lewis road", "kapiti", "puhoi", "fresh n fruity", "fresh'n fruity", "de winkel",
                "primo", "calci yum", "calciyum", "country goodness", "dairyworks", "perfect italiano")),

            // ── Bakery (bread) ──
            Rule("Bakery", listOf("bread", "loaf", "bun", "buns", "bagel", "bagels", "croissant",
                "baguette", "roll", "rolls", "wrap", "wraps", "tortilla", "pita", "naan", "muffin",
                "donut", "doughnut", "scone", "vogel", "vogels", "molenberg", "mackenzie",
                "burgen", "ciabatta", "focaccia", "crumpet", "crumpets", "english muffin",
                "ernest adams", "freya", "freyas", "natures fresh", "nature's fresh", "sourdough", "sour dough")),

            // ── Baking (flour/sugar/baking goods + foil/wrap/baking paper) ──
            Rule("Baking", listOf("flour", "sugar", "brown sugar", "icing sugar", "caster sugar",
                "baking powder", "baking soda", "yeast", "vanilla", "cocoa", "choc chips",
                "chocolate chips", "cornflour", "custard powder", "condensed milk", "golden syrup",
                "honey baking", "edmonds", "tartaric", "cake mix", "baking", "desiccated coconut",
                "almond meal", "raisins", "sultanas", "cooking chocolate", "baking soda",
                "tin foil", "alfoil", "foil", "glad wrap", "cling film", "cling wrap", "baking paper",
                "gladwrap", "mixed spice", "self raising", "self-raising")),

            // ── Dried & Oils (oils, vinegars, stock, spices/herbs, dried goods) ──
            Rule("Dried & Oils", listOf("oil", "olive oil", "canola oil", "vegetable oil", "rice bran oil",
                "spray oil", "sesame oil", "coconut oil", "vinegar", "balsamic", "salt", "pepper",
                "peppercorns", "spice", "spices", "cinnamon", "cumin", "paprika", "smoked paprika",
                "curry powder", "oregano", "thyme", "rosemary", "turmeric", "coriander seeds", "chilli flakes",
                "chilli powder", "mixed herbs", "bay leaves", "nutmeg", "ginger powder", "garlic powder",
                "stock", "stock cubes", "stock powder", "lentils", "split peas", "dried fruit",
                "dried apricots", "banana chips", "trail mix", "dried beans", "couscous dry")),

            // ── International ──
            Rule("International", listOf("salsa", "seaweed", "nori", "sushi", "taco", "tacos", "tortilla wrap",
                "curry paste", "miso", "ramen", "kimchi", "sriracha", "wasabi", "tahini", "couscous",
                "quinoa", "poppadom", "pappadum", "naan kit", "falafel", "dukkah", "harissa", "chipotle",
                "polenta", "rice paper", "coconut milk")),

            // ── Snacks (crackers, lollies, biscuits) ──
            Rule("Snacks", listOf("crackers", "biscuits", "biscuit", "cookies", "tim tam", "timtam",
                "chocolate", "cadbury", "whittakers", "lollies", "candy", "lolly", "snack", "popcorn",
                "nuts", "muesli bar", "museli bar", "scroggin", "pretzels", "rice crackers", "shapes",
                "gum", "mints", "marshmallow", "jet planes", "snakes", "barbecue shapes", "chippies snack",
                "griffins", "griffin's", "toffee pops", "mallowpuffs", "mallow puffs", "squiggles",
                "gingernuts", "ginger nuts", "wine biscuits", "krispie", "mint slice", "arnotts",
                "arnott's", "afghans", "le snak")),

            // ── Chips & Drinks (chips + juice/soft drinks) ──
            Rule("Chips & Drinks", listOf("chips", "crisps", "bluebird", "doritos", "pringles", "corn chips",
                "juice", "fizzy", "soft drink", "coke", "cola", "sprite", "lemonade", "l&p", "fanta",
                "sparkling water", "cordial", "raro", "powerade", "energy drink", "red bull", "v energy",
                "soda", "ginger beer", "tonic", "sodastream", "proper crisps", "copper kettle", "heartland",
                "twisties", "cheezels", "rashuns", "burger rings", "grain waves", "just juice",
                "fresh up", "keri", "charlies", "charlie's", "bundaberg", "phoenix drink")),

            // ── Frozen (general) ──
            Rule("Frozen", listOf("frozen veg", "frozen vegetables", "frozen peas", "frozen chips",
                "frozen berries", "frozen fish", "hash browns", "frozen fruit", "ice",
                "tip top", "much moore", "birds eye", "mccain", "talleys", "talley's", "sara lee")),

            // ── Health & Beauty ──
            Rule("Health & Beauty", listOf("shampoo", "conditioner", "soap", "body wash", "deodorant",
                "toothpaste", "toothbrush", "floss", "mouthwash", "razor", "shaving", "moisturiser",
                "vicks", "cold and flu", "lozenges", "throat", "cough", "vapour rub", "vaporub",
                "panadol", "paracetamol", "nurofen", "ibuprofen", "antiseptic", "dettol",
                "moisturizer", "sunscreen", "panadol", "paracetamol", "nurofen", "ibuprofen", "vitamins",
                "plasters", "bandaid", "band-aid", "cotton buds", "makeup", "lip balm", "hand sanitiser",
                "tampons", "pads", "sanitary", "tissues", "tissue", "wipes face", "cotton wool",
                "hand cream", "panty liners")),

            // ── Baby ──
            Rule("Baby", listOf("nappies", "nappy", "diapers", "baby food", "formula", "rusks",
                "baby wipes", "huggies", "dummy", "baby", "infant", "treasures")),

            // ── Pet ──
            Rule("Pet", listOf("dog food", "cat food", "kibble", "whiskas", "jimbo", "chef pet",
                "cat litter", "pet", "dog roll", "purina", "tux", "fish food", "bird seed",
                "chook food", "chicken feed", "pellets", "hay", "dog biscuits", "cat biscuits")),

            // ── Household (cleaning, dishwash, gloves, bin liners) ──
            Rule("Household", listOf("toilet paper", "loo paper", "paper towels", "paper towel",
                "napkins", "serviettes", "dishwash", "dish soap", "dishwashing", "dishwasher tablets",
                "detergent", "washing powder", "laundry powder", "laundry liquid", "fabric softener",
                "surf", "persil", "bleach", "spray clean", "spray n wipe", "cleaner", "rubbish bags",
                "bin liners", "bin bags", "batteries", "matches", "candles", "sponges", "gloves",
                "ziplock", "zip lock", "napisan", "jif", "windex", "air freshener", "scrubbing brush",
                "earthwise", "ecostore", "sunlight liquid", "sunlight soap")),

            // ── Canned & Packaged (general tinned/jarred, lower priority) ──
            Rule("Canned & Packaged", listOf("chickpeas", "lentils tin", "olives", "pickles", "gherkins",
                "mayo", "mayonnaise", "mustard", "chutney", "relish", "jam jar", "marmite jar",
                "watties", "wattie's", "oak canned", "oak fruit",
                "peanut butter jar", "spreads", "tinned")),

            // ── Bulk Bins ──
            Rule("Bulk Bins", listOf("bulk bin", "bulk", "loose nuts", "trail mix", "dried fruit",
                "scroggin bulk", "loose lollies", "pick n mix")),

            // ── Alcohol ──
            Rule("Alcohol", listOf("beer", "wine", "red wine", "white wine", "sav", "sauvignon", "pinot",
                "rose wine", "bourbon", "whisky", "whiskey", "vodka", "gin", "rum", "tequila", "cider",
                "rtd", "spirits", "champagne", "prosecco", "lager", "ale", "ipa", "moscato", "brandy",
                "speights", "speight's", "steinlager", "export gold", "monteiths", "monteith's",
                "garage project", "panhead", "waikato draught", "lion brown", "tui beer")),
        )

        fun suggest(title: String): String? {
            val t = " " + title.lowercase().trim() + " "
            // First: high-priority overrides (specific phrases beat broad words).
            for (rule in overrideRules) if (anyWord(t, rule.keywords)) return rule.tagLabel
            // Then: section/brand rules, first match wins.
            for (rule in rules) if (anyWord(t, rule.keywords)) return rule.tagLabel
            return null
        }
    }
}

/** Stable, distinct-ish colours for auto-created grocery section tags, and the
 *  aisle sort order used when grouping a grocery list by tag. */
object GroceryTagColors {
    private val map = mapOf(
        "Fresh Produce" to 0xFF4CAF50,     // green
        "Breakfast" to 0xFFFFD54F,         // yellow
        "Canned & Packaged" to 0xFF8D6E63, // brown
        "Pasta & Sauces" to 0xFFD84315,    // deep red-orange
        "Meat & Seafood" to 0xFFEF5350,    // red
        "Health & Beauty" to 0xFFF06292,   // pink
        "Baby" to 0xFFBA68C8,              // light purple
        "Pet" to 0xFFA1887F,               // warm grey
        "Household" to 0xFF90A4AE,         // blue grey
        "Snacks" to 0xFFFF8A65,            // deep orange
        "Frozen" to 0xFF4DD0E1,            // cyan
        "Chiller" to 0xFF4FC3F7,           // light blue
        "Baking" to 0xFFFFB74D,            // amber
        "Dried & Oils" to 0xFFC0CA33,      // olive/lime
        "International" to 0xFF26A69A,     // teal
        "Chips & Drinks" to 0xFF9CCC65,    // lime
        "Bakery" to 0xFFD7A86E,            // tan
        "Bulk Bins" to 0xFF795548,         // dark brown
        "Alcohol" to 0xFF8E24AA            // deep purple
    )
    fun forLabel(label: String): Long = map[label] ?: 0xFF6B7280
}
