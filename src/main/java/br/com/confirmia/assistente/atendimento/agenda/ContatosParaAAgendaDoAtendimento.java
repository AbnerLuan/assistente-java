package br.com.confirmia.assistente.atendimento.agenda;

import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.ContatoDaConversa;
import br.com.confirmia.assistente.agenda.ContatosParaAAgenda;
import br.com.confirmia.assistente.atendimento.ContatosIgnorados;
import br.com.confirmia.assistente.atendimento.EstadoDaConversa;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O contato de uma conversa para a agenda (spec AG3, DAG3.7): o nome é o apelido da conversa (ou o telefone, se ela não tem apelido) e o telefone sai do jid, em dígitos. Só conversa individual. A
 * porta é da agenda e esta é a implementação, para a agenda não depender do atendimento. O RLS esconde a conversa de outro cliente.
 */
@Component
@NoPerfilAtendimento
class ContatosParaAAgendaDoAtendimento implements ContatosParaAAgenda {

	private static final int NOME_MAXIMO = 120;
	private static final Pattern TELEFONE_DO_JID = Pattern.compile("^([0-9]{8,20})@s[.]whatsapp[.]net$");

	private final JdbcClient jdbc;
	private final EstadoDaConversa estado;

	ContatosParaAAgendaDoAtendimento(JdbcClient jdbc, EstadoDaConversa estado) {
		this.jdbc = jdbc;
		this.estado = estado;
	}

	@Override
	public Optional<Long> conversaDoTelefone(long agendaId, String nome, String telefoneBruto) {
		// O mesmo caminho do envio da AG5: telefone em E.164 (com o 55); forma inválida não abre conversa
		String telefone = ConversaParaOEnvio.telefoneE164(telefoneBruto);
		if (telefone == null) {
			return Optional.empty();
		}
		List<Long> numeros = jdbc
				.sql("SELECT an.numero_id FROM agenda_numero an JOIN numero n ON n.id = an.numero_id WHERE an.agenda_id = ? ORDER BY an.numero_id")
				.param(agendaId).query(Long.class).list();
		for (long numeroId : numeros) {
			var existente = jdbc.sql("SELECT id FROM conversa WHERE numero_id = ? AND tipo_jid = 'individual' AND " + ContatosIgnorados.chaveSql("jid") + " = "
					+ ContatosIgnorados.chaveSql("?::text") + " ORDER BY id LIMIT 1").params(numeroId, telefone).query(Long.class).optional();
			if (existente.isPresent()) {
				return existente;
			}
		}
		if (numeros.isEmpty()) {
			return Optional.empty();
		}
		long numeroId = numeros.getFirst();
		String instancia = jdbc.sql("SELECT instancia FROM numero WHERE id = ?").param(numeroId).query(String.class).optional().orElse("");
		return Optional.of(estado.abrirConversa(numeroId, instancia == null ? "" : instancia, telefone + "@s.whatsapp.net", nome).id());
	}

	private record Linha(String jid, String apelido, long numeroId) {
	}

	@Override
	public Optional<ContatoDaConversa> daConversa(long conversaId) {
		return jdbc.sql("SELECT jid, apelido, numero_id FROM conversa WHERE id = ? AND tipo_jid = 'individual'").param(conversaId)
				.query((rs, i) -> new Linha(rs.getString("jid"), rs.getString("apelido"), rs.getLong("numero_id"))).optional().map(linha -> {
					Matcher m = TELEFONE_DO_JID.matcher(linha.jid());
					String telefone = m.matches() ? m.group(1) : null;
					String apelido = linha.apelido() == null ? "" : linha.apelido().strip();
					String nome = !apelido.isEmpty() ? apelido : telefone != null ? telefone : "Contato";
					if (nome.codePointCount(0, nome.length()) > NOME_MAXIMO) {
						nome = nome.substring(0, nome.offsetByCodePoints(0, NOME_MAXIMO));
					}
					return new ContatoDaConversa(nome, telefone, linha.numeroId());
				});
	}
}
