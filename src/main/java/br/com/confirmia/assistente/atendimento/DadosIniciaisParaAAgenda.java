package br.com.confirmia.assistente.atendimento;

import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.DadosIniciaisDaAgenda;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O que a agenda padrão copia do atendimento (spec AG1, DA5): o horário e o fuso do número de menor id do cliente com horário não vazio, o nome do negócio e os números. A porta é da agenda e
 * esta é a implementação, para a agenda não depender do atendimento.
 */
@Component
@NoPerfilAtendimento
class DadosIniciaisParaAAgenda implements DadosIniciaisDaAgenda {

	private static final int NOME_MAXIMO = 60;

	private final JdbcClient jdbc;

	DadosIniciaisParaAAgenda(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public List<Long> numeros() {
		return jdbc.sql("SELECT id FROM numero ORDER BY id").query(Long.class).list();
	}

	private record Horario(String json, String fuso) {
	}

	private Optional<Horario> doNumero() {
		return jdbc.sql("SELECT horario_json::text AS json, fuso FROM atendimento_config WHERE papel = 'atendimento' AND horario_json::text NOT IN ('{}', 'null') ORDER BY numero_id LIMIT 1")
				.query((rs, i) -> new Horario(rs.getString("json"), rs.getString("fuso"))).optional();
	}

	@Override
	public Optional<String> horarioJson() {
		return doNumero().map(Horario::json);
	}

	@Override
	public Optional<String> fuso() {
		return doNumero().map(Horario::fuso);
	}

	@Override
	public String nomeDoNegocio() {
		String exibicao = jdbc.sql("SELECT nome_exibicao FROM painel_do_cliente").query(String.class).optional().orElse("");
		String nome = exibicao.isBlank() ? jdbc.sql("SELECT nome FROM cliente WHERE id = ?").param(ContextoDoCliente.exigir().valor()).query(String.class).optional().orElse("") : exibicao;
		int pontos = nome.codePointCount(0, nome.length());
		return pontos <= NOME_MAXIMO ? nome : nome.substring(0, nome.offsetByCodePoints(0, NOME_MAXIMO));
	}
}
