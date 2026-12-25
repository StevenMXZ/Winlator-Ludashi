package com.winlator.cmod.bigpicture.steamgrid;

import retrofit2.Call;
import retrofit2.http.GET;
import retrofit2.http.Header;
import retrofit2.http.Path;
import retrofit2.http.Query;

public interface SteamGridDBApi {

    @GET("search/autocomplete/{term}")
    Call<SteamGridSearchResponse> searchGame(
            @Header("Authorization") String authHeader,
            @Path("term") String searchTerm
    );

    @GET("heroes/steam/{appId}")
    Call<SteamGridGridsResponse> getSteamHeroes(
            @Header("Authorization") String authToken,
            @Path("appId") int appId,
            @Query("types") String types,
            @Query("nsfw") String nsfw,
            @Query("humor") String humor
    );

    @GET("grids/steam/{appId}")
    Call<SteamGridGridsResponse> getSteamGrids(
            @Header("Authorization") String authToken,
            @Path("appId") int appId,
            @Query("styles") String styles,
            @Query("dimensions") String dimensions,
            @Query("types") String types
    );

    @GET("heroes/game/{gameId}")
    Call<SteamGridGridsResponse> getHeroes(
            @Header("Authorization") String authToken,
            @Path("gameId") int gameId,
            @Query("types") String types,
            @Query("nsfw") String nsfw,
            @Query("humor") String humor
    );

    @GET("grids/game/{gameId}")
    Call<SteamGridGridsResponse> getGridsByGameId(
            @Header("Authorization") String authToken,
            @Path("gameId") int gameId,
            @Query("styles") String styles,           // Example: "alternate"
            @Query("dimensions") String dimensions,   // Example: "600x900"
            @Query("types") String types              // Example: "static"
    );




}
