package br.com.confirmia.assistente.agentes;

import java.util.Map;

import br.com.confirmia.assistente.historico.ExibicaoDeMensagem;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.base.whatsapp.Entrada;
import br.com.confirmia.assistente.base.whatsapp.Jids;

/**
 * Como a fala do usuário e a resposta ficam no histórico (agentes.py:824-838 e :918-934, :1018-1024): a mesma para todo destino.
 * O sufixo do número vem antes do nome, o marcador depois do prefixo, e o digitado passa por {@code escaparDigitado}.
 */
public final class EscritaDoHistorico {

	/** Marcador depois do prefixo: o Claude sabe que o texto veio de uma imagem ou de uma transcrição. */
	private static final Map<String, String> MARCADORES = Map.of("imagem", "[imagem]", "audio", "[áudio]", "midia", "[mídia]");

	private EscritaDoHistorico() {
	}

	/** {@code (…NNNN) Nome} ou {@code (…????) Participante}: o sufixo do número vem antes do nome, que a pessoa escolhe. */
	public static String quemFala(Entrada entrada) {
		String autor = entrada.autorJid();
		String nome = Jids.limparNome(entrada.autorNome() == null ? "" : entrada.autorNome());
		String numero = autor == null ? "" : autor.split("@", -1)[0];
		// Número com menos de 4 dígitos não completa o (…NNNN); completar com zeros o faria passar pelo de quem termina em 0171
		if (!Jids.valido(autor) || !autor.endsWith("@s.whatsapp.net") || numero.length() < 4) {
			return "(…????) " + (nome.isEmpty() ? "Participante" : nome);
		}
		return "(…" + numero.substring(numero.length() - 4) + ") " + (nome.isEmpty() ? numero : nome);
	}

	public static String prefixoDoUsuario(Entrada entrada, boolean grupo, String carimbo) {
		return grupo ? carimbo + " " + quemFala(entrada) + ":" : carimbo;
	}

	/** A fala do usuário como fica no histórico. Em grupo, o corpo já chega recuado do webhook. */
	public static String conteudoDoUsuario(Entrada entrada, boolean grupo, String carimbo) {
		String prefixo = prefixoDoUsuario(entrada, grupo, carimbo);
		String marcador = MARCADORES.get(entrada.tipo());
		if (marcador != null) {
			return PythonTexto.strip(prefixo + " " + marcador + " " + ExibicaoDeMensagem.escaparDigitado(entrada.texto(), false));
		}
		return prefixo + " " + ExibicaoDeMensagem.escaparDigitado(entrada.texto(), true);
	}

	/** A resposta como fica no histórico. Em grupo, recuada como a fala dos participantes, a 1ª linha inclusive. */
	public static String conteudoDoAssistente(String texto, boolean grupo) {
		return grupo ? "  " + PythonTexto.recuarLinhas(texto) : texto;
	}
}
