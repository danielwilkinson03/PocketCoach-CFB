package com.pocketcoach.engine.data

/** Generic name parts for generated players. Combinations are random; no real players. */
object Names {
    /** A last name for someone called [first], never the same word ("Carter Carter"). */
    fun lastFor(first: String, rng: kotlin.random.Random): String {
        var pick = this.last[rng.nextInt(this.last.size)]
        while (pick == first) pick = this.last[rng.nextInt(this.last.size)]
        return pick
    }

    val first = listOf(
        "Aaron", "Adrian", "Aidan", "Alex", "Andre", "Austin", "Bailey", "Ben", "Blake", "Bo", "Brady", "Brandon",
        "Brock", "Bryce", "Caleb", "Cam", "Carson", "Carter", "Chase", "Chris", "Cole", "Colton", "Connor", "Cooper",
        "Corey", "Dallas", "Damon", "Dante", "Darius", "Davis", "Dawson", "Deion", "Derek", "Devin", "Dominic", "Drew",
        "Dylan", "Eli", "Elijah", "Emmett", "Ethan", "Evan", "Gabe", "Garrett", "Grant", "Gray", "Hayden", "Hunter",
        "Isaac", "Isaiah", "Jace", "Jackson", "Jalen", "Jamal", "James", "Jaylen", "Jordan", "Josh", "Julian", "Justin",
        "Kai", "Kaden", "Keegan", "Keith", "Kendall", "Kyle", "Lamar", "Landon", "Lane", "Leo", "Levi", "Logan",
        "Lucas", "Malik", "Marcus", "Mason", "Max", "Micah", "Miles", "Nate", "Nico", "Noah", "Omar", "Owen",
        "Parker", "Quinn", "Reed", "Reggie", "Riley", "Ryan", "Sam", "Seth", "Shane", "Silas", "Tanner", "Tate",
        "Terrell", "Trey", "Tristan", "Ty", "Tyler", "Victor", "Wade", "Wes", "Xavier", "Zach", "Zion",
    )
    val last = listOf(
        "Adams", "Allen", "Alvarez", "Bailey", "Baker", "Banks", "Barnes", "Bell", "Bennett", "Brooks", "Brown", "Bryant",
        "Burke", "Butler", "Carter", "Chambers", "Clark", "Coleman", "Collins", "Cook", "Cooper", "Cruz", "Daniels",
        "Davis", "Dawson", "Dixon", "Douglas", "Edwards", "Ellis", "Evans", "Fisher", "Fleming", "Ford", "Foster",
        "Franklin", "Garcia", "Gibson", "Graham", "Grant", "Gray", "Green", "Griffin", "Hall", "Hamilton", "Harper",
        "Harris", "Hayes", "Henderson", "Hill", "Holmes", "Howard", "Hughes", "Jackson", "James", "Jenkins", "Johnson",
        "Jones", "Jordan", "Keller", "Kelly", "King", "Knight", "Lane", "Lewis", "Long", "Lopez", "Marshall", "Martin",
        "Mason", "McCoy", "Miller", "Mitchell", "Moore", "Morgan", "Morris", "Murphy", "Nelson", "Owens", "Parker",
        "Patterson", "Perry", "Peters", "Porter", "Powell", "Price", "Reed", "Reynolds", "Rivera", "Roberts", "Robinson",
        "Rogers", "Ross", "Russell", "Sanders", "Scott", "Shaw", "Simmons", "Smith", "Spencer", "Stewart", "Sullivan",
        "Taylor", "Thomas", "Thompson", "Tucker", "Turner", "Walker", "Wallace", "Ward", "Warren", "Washington",
        "Watson", "Webb", "Wells", "West", "White", "Williams", "Wilson", "Wood", "Wright", "Young",
    )
}
