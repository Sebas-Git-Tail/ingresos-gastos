// Saca valores de prueba de Monocypher (lo que usa la PC) para comparar la criptografía en Kotlin.
//   gcc -O2 -I<comun-qt>/terceros/monocypher herramientas/vectores.c <comun-qt>/terceros/monocypher/monocypher.c \
//       -o herramientas/vectores && herramientas/vectores > src/test/resources/vectores-monocypher.json
// Los datos de entrada salen de un generador fijo: siempre da lo mismo.
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include "monocypher.h"

static uint64_t estado = 0x5eba57a11ca4f00dULL;
static uint8_t azar(void)
{
    estado ^= estado << 13; estado ^= estado >> 7; estado ^= estado << 17;
    return (uint8_t)(estado >> 24);
}
static void llenar(uint8_t *b, size_t n) { for (size_t i = 0; i < n; i++) b[i] = azar(); }
static void hex(const char *nombre, const uint8_t *b, size_t n, int coma)
{
    printf("\"%s\":\"", nombre);
    for (size_t i = 0; i < n; i++) printf("%02x", b[i]);
    printf("\"%s", coma ? "," : "");
}

int main(void)
{
    printf("{\n\"elligator\":[\n");
    for (int i = 0; i < 64; i++) {
        uint8_t oculto[32], punto[32];
        llenar(oculto, 32);
        if (i == 0) memset(oculto, 0, 32);
        if (i == 1) memset(oculto, 0xff, 32);
        crypto_elligator_map(punto, oculto);
        printf("{"); hex("oculto", oculto, 32, 1); hex("punto", punto, 32, 0); printf("}%s\n", i < 63 ? "," : "");
    }
    printf("],\n\"x25519\":[\n");
    for (int i = 0; i < 32; i++) {
        uint8_t secreta[32], oculto[32], base[32], pub[32], pubEstandar[32];
        llenar(secreta, 32); llenar(oculto, 32);
        crypto_elligator_map(base, oculto);
        crypto_x25519(pub, secreta, base);
        crypto_x25519_public_key(pubEstandar, secreta);
        printf("{"); hex("secreta", secreta, 32, 1); hex("base", base, 32, 1); hex("pub", pub, 32, 1);
        hex("pubEstandar", pubEstandar, 32, 0); printf("}%s\n", i < 31 ? "," : "");
    }
    printf("],\n\"blake2b\":[\n");
    const size_t claves[] = {0, 1, 16, 32, 64};
    const size_t mensajes[] = {0, 3, 127, 128, 129, 300};
    const size_t salidas[] = {16, 32, 64};
    int primero = 1;
    for (size_t c = 0; c < 5; c++) for (size_t m = 0; m < 6; m++) for (size_t s = 0; s < 3; s++) {
        uint8_t clave[64], mensaje[300], h[64];
        llenar(clave, claves[c]); llenar(mensaje, mensajes[m]);
        crypto_blake2b_keyed(h, salidas[s], clave, claves[c], mensaje, mensajes[m]);
        printf("%s{", primero ? "" : ",\n"); primero = 0;
        hex("clave", clave, claves[c], 1); hex("mensaje", mensaje, mensajes[m], 1); hex("hash", h, salidas[s], 0);
        printf("}");
    }
    printf("\n],\n\"aead\":[\n");
    const size_t tamanos[] = {0, 1, 15, 16, 17, 63, 64, 65, 129, 1000};
    for (int i = 0; i < 10; i++) {
        uint8_t clave[32], nonce[24] = {0}, plano[1000], salida[1016];
        uint64_t contador = (uint64_t)i * 977 + (i == 9 ? 0x123456789ULL : 0);
        llenar(clave, 32); llenar(plano, tamanos[i]);
        for (int j = 0; j < 8; j++) nonce[j] = (uint8_t)(contador >> (8 * j));
        crypto_aead_lock(salida + 16, salida, clave, nonce, NULL, 0, plano, tamanos[i]);
        printf("{\"contador\":%llu,", (unsigned long long)contador);
        hex("clave", clave, 32, 1); hex("plano", plano, tamanos[i], 1); hex("salida", salida, 16 + tamanos[i], 0);
        printf("}%s\n", i < 9 ? "," : "");
    }
    printf("]\n}\n");
    return 0;
}
