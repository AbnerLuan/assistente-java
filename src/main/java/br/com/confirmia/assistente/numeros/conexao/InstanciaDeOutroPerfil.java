package br.com.confirmia.assistente.numeros.conexao;

/** A instância é do outro perfil: esta instalação nunca a opera (numeros.InstanciaDeOutroPerfil). */
public class InstanciaDeOutroPerfil extends RuntimeException {

	public InstanciaDeOutroPerfil(String instancia) {
		super(instancia, null, false, false);
	}
}
