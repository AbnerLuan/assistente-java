package br.com.confirmia.assistente.atendimento.envios;

import java.util.HashSet;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.ComandosDoAtendente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.whatsapp.Telefones;

/** Os telefones do envio em massa (envio_massa.py:75-108): a normalização de um valor e os telefones do próprio bot. */
@Component
@NoPerfilAtendimento
public class TelefonesDoEnvio {

	/** Um telefone E.164 brasileiro só com dígitos, ou o motivo da recusa; um dos dois é nulo. */
	public record Um(@Nullable String telefone, @Nullable String motivo) {
	}

	private final JdbcClient jdbc;
	private final ComandosDoAtendente comandos;

	TelefonesDoEnvio(JdbcClient jdbc, ComandosDoAtendente comandos) {
		this.jdbc = jdbc;
		this.comandos = comandos;
	}

	/** Só os dígitos {@code 0-9} ASCII (o {@code re.sub(r"[^0-9]", "", ...)}). */
	static String soDigitos(String texto) {
		var digitos = new StringBuilder();
		for (int i = 0; i < texto.length(); i++) {
			char c = texto.charAt(i);
			if (c >= '0' && c <= '9') {
				digitos.append(c);
			}
		}
		return digitos.toString();
	}

	/** {@code _um_telefone}: a regra mora em {@link Telefones#normalizar}; tipo que não é texto não tem dígitos. */
	public static Um umTelefone(Object valor) {
		var n = Telefones.normalizar(valor);
		return new Um(n.telefone(), n.motivo());
	}

	/** O telefone de todo número com telefone gravado, em todas as formas (com e sem o nono dígito): vem do ownerJid, muitas vezes sem o 9. */
	public Set<String> telefonesDoBot() {
		var saida = new HashSet<String>();
		for (String telefone : jdbc.sql("SELECT telefone FROM numero WHERE telefone IS NOT NULL").query(String.class).list()) {
			String digitos = soDigitos(telefone == null ? "" : telefone);
			if (!digitos.isEmpty()) {
				saida.addAll(comandos.formasDoTelefone(digitos));
			}
		}
		return saida;
	}
}
