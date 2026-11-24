package br.com.confirmia.assistente.atendimento.painel;

import java.util.ArrayList;
import java.util.List;

import br.com.confirmia.assistente.atendimento.ComandosDoAtendente;
import br.com.confirmia.assistente.base.json.JsonDoPythonLido;
import br.com.confirmia.assistente.base.texto.PythonTexto;

/** Os telefones autorizados a mandar comandos (tarefas.py:120-133 e :386-387, spec 27): a lista normalizada e o JSON gravado. */
public final class AutorizadosDeComandos {

	static final int MAXIMO = 100;

	private AutorizadosDeComandos() {
	}

	/**
	 * Cada telefone pelo {@code normalizar_telefone}, sem repetidos e na ordem. {@link IllegalArgumentException} com a posição
	 * (de 1 em diante) do primeiro inválido, ou se passar de 100. Elemento nulo ou que não é texto é inválido.
	 */
	public static List<String> normalizar(List<?> lista) {
		var vistos = new ArrayList<String>();
		int posicao = 0;
		for (Object texto : lista) {
			posicao++;
			String telefone = texto instanceof String s ? ComandosDoAtendente.normalizarTelefone(PythonTexto.strip(s)) : null;
			if (telefone == null) {
				throw new IllegalArgumentException("o telefone autorizado " + posicao + " é inválido");
			}
			if (!vistos.contains(telefone)) {
				vistos.add(telefone);
			}
		}
		if (vistos.size() > MAXIMO) {
			throw new IllegalArgumentException("no máximo " + MAXIMO + " telefones autorizados");
		}
		return vistos;
	}

	/** O {@code json.dumps(lista)} do Python: {@code ["a", "b"]}. */
	public static String json(List<String> lista) {
		return JsonDoPythonLido.dumps(lista, true);
	}
}
