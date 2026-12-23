dependencies {
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    testImplementation("junit:junit:4.13.2")
}

// Use an integer for version numbers
version = 3

cloudstream {
    // All of these properties are optional, you can safely remove any of them.

    description = "MovieLinkBD movies, series, dramas and anime. FSL-first playback and downloads."
    authors = listOf("jnkyst")

    /**
    * Status int as one of the following:
    * 0: Down
    * 1: Ok
    * 2: Slow
    * 3: Beta-only
    **/
    status = 1 // Will be 3 if unspecified

    tvTypes = listOf("Movie", "TvSeries", "AsianDrama", "Anime")

    requiresResources = true
    language = "en"

    iconUrl = "https://img.movielinkapp.com/img/icon-mlbd.png"
}

android {
    buildFeatures {
        buildConfig = true
        viewBinding = true
    }
}