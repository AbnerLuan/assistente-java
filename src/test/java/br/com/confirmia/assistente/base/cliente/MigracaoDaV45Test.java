package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/** CAG2.16 (spec AG2): a V45 sobe sobre a V44 com a agenda e o uso que já existem, acrescenta {@code agenda.ligada_em} (nula) e o tipo {@code agenda_sugestao} em {@code uso}, e o uso aceita os tipos de antes. */
class MigracaoDaV45Test {

	private static final String USO = "INSERT INTO uso (jid, modelo, tipo, custo_usd, criado_em) VALUES ('-', 'm', '%s', 0, now())";

	@Test
	void a_v45_acrescenta_ligada_em_nula_e_o_tipo_novo_sem_perder_o_que_existe() {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, "44");
		banco.semearComoDono(1, "INSERT INTO agenda (id, nome, fuso, criado_em, atualizado_em) VALUES (1, 'Agenda', 'America/Sao_Paulo', now(), now())",
				"INSERT INTO agenda (id, nome, fuso, ativa, criado_em, atualizado_em) VALUES (2, 'Ligada', 'America/Sao_Paulo', true, now(), '2026-11-30T10:00:00Z')",
				USO.formatted("extracao"));
		var s = banco.comoSuperusuario();
		assertThat(MigracaoDaV44Test.um(s, "SELECT count(*) FROM information_schema.columns WHERE table_name = 'agenda' AND column_name = 'ligada_em'"))
				.isEqualTo("0");
		assertThatThrownBy(() -> banco.semearComoDono(1, USO.formatted("agenda_sugestao"))).as("antes da V45 o tipo não existe").isNotNull();

		assertThat(SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP)).as("a V45, a V46, a V47 e a V48 são novas sobre a V44")
				.isEqualTo(UltimaMigracao.TOTAL - 44);
		assertThat(MigracaoDaV44Test.um(s, "SELECT max(version::int)::text FROM flyway_schema_history WHERE success")).isEqualTo(UltimaMigracao.VERSAO);
		assertThat(MigracaoDaV44Test.um(s, "SELECT count(*) FROM agenda WHERE id = 1 AND ligada_em IS NULL"))
				.as("a agenda desligada de antes fica com ligada_em nula")
				.isEqualTo("1");
		assertThat(MigracaoDaV44Test.um(s, "SELECT count(*) FROM agenda WHERE id = 2 AND ligada_em = atualizado_em AND ligada_em IS NOT NULL"))
				.as("a agenda ativa de antes já foi ligada: abre as abas")
				.isEqualTo("1");
		assertThat(MigracaoDaV44Test.um(s, "SELECT is_nullable FROM information_schema.columns WHERE table_name = 'agenda' AND column_name = 'ligada_em'"))
				.isEqualTo("YES");
		assertThat(MigracaoDaV44Test.um(s, "SELECT data_type FROM information_schema.columns WHERE table_name = 'agenda' AND column_name = 'ligada_em'"))
				.isEqualTo("timestamp with time zone");
		for (String tipo : new String[]{"resposta", "extracao", "resumo", "atendimento_sombra", "atendimento_resposta", "agenda_sugestao"}) {
			banco.semearComoDono(1, USO.formatted(tipo));
		}
		assertThatThrownBy(() -> banco.semearComoDono(1, USO.formatted("inventado"))).as("o CHECK continua fechado").isNotNull();
		assertThat(MigracaoDaV44Test.um(s, "SELECT count(*) FROM uso")).isEqualTo("7");
	}
}
