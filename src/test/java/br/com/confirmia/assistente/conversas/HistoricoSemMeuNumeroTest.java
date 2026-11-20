package br.com.confirmia.assistente.conversas;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/**
 * D5 da spec 06: no PESSOAL, sem {@code MEU_NUMERO} o Java sobe (o Python não subiria) e nenhuma mensagem conta como
 * migrada, com a rota respondendo 200 e os blocos como texto cru. É um desvio consciente, registrado em
 * {@code docs/pendencias.md}.
 */
@TestPropertySource(properties = "assistente.meu-numero=")
class HistoricoSemMeuNumeroTest extends BaseDeConversas {

	@Autowired
	private HistoricoMigrado historico;

	@Test
	void d5_sem_meu_numero_o_contexto_sobe_e_nada_conta_como_migrado() {
		long c = novaConversa(n1, MEU_JID, 1);
		long m = mensagem(c, "assistant", BLOCOS_IMAGEM, null);
		meta("migracao_v1", "2026-09-01T10:00:00");
		meta("migracao_v1_ultimo_id", String.valueOf(m));
		historicoMigrado("", "[{\"role\": \"user\", \"content\": \"a\"}]");
		assertThat(historico.limitesDaMigracao()).isNull();
		assertThat(historico.foiMigrada(m, c, null, historico.limitesDaMigracao())).isFalse();
		var item = ok(leitura(url(c, "/mensagens"))).get("mensagens").get(0);
		assertThat(item.get("tipo").asString()).isEqualTo("texto");
		assertThat(item.get("texto").asString()).isEqualTo(BLOCOS_IMAGEM);
	}

	@Test
	void d5_sem_meu_numero_o_resto_das_rotas_de_conversa_funciona() {
		long c = novaConversa(n1, JID_A, 1);
		assertThat(status(leitura("/api/conversas"))).isEqualTo(200);
		assertThat(status(leitura(url(c)))).isEqualTo(200);
		assertThat(status(leitura(url(c, "/mensagens")))).isEqualTo(200);
	}
}
