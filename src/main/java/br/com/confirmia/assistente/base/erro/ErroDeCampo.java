package br.com.confirmia.assistente.base.erro;

import java.util.List;

/** Um item do 422 de validação: onde ({@code loc}) e o quê ({@code msg}); é tudo o que o painel lê. */
public record ErroDeCampo(List<Object> loc, String msg) {
}
