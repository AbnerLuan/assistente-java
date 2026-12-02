package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.atendimento.ContatosIgnorados;
import br.com.confirmia.assistente.atendimento.HashDaSupressao;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;

/**
 * QA da AG5, achado 5: o "sem interesse" casa pela forma comparável do {@link ContatosIgnorados#chaveSql} (telefone cru, jid, com ou sem o nono dígito), com a marca em claro ou em
 * hash, só no número da marca, e a chave do Java é a mesma do SQL.
 */
class SemInteressePelaChaveTest extends BaseDaConfirmacao {

	private static final String COM_NONO = "5542999990001";
	private static final String SEM_NONO = "554299990001";

	@Autowired
	ElegibilidadeDoContato elegibilidade;
	@Autowired
	HashDaSupressao supressao;

	private void marcar(long numeroId, String valor) {
		semearAg("INSERT INTO contato_sem_retomada (numero_id, jid, origem, criado_em) VALUES (" + numeroId + ", '" + valor + "', 'palavra', now())");
	}

	private List<String> formas() {
		return List.of(COM_NONO, SEM_NONO, COM_NONO + SUFIXO, SEM_NONO + SUFIXO);
	}

	@Test
	void qa_ag5_achado5_marca_em_claro_casa_com_o_telefone_cru_e_o_jid_com_e_sem_o_nono_digito() {
		for (String marca : formas()) {
			semearAg("DELETE FROM contato_sem_retomada");
			marcar(numA, marca);
			for (String contato : formas()) {
				assertThat(elegibilidade.motivoDoContato(numA, contato)).as("marca %s, contato %s", marca, contato)
						.isEqualTo(Optional.of(ElegibilidadeDoContato.SEM_INTERESSE));
			}
		}
	}

	@Test
	void qa_ag5_achado5_marca_em_hash_antigo_ou_hmac_casa_com_todas_as_formas_do_contato() {
		long tenant = ContextoDoCliente.exigir().valor();
		for (String jidGravado : List.of(COM_NONO + SUFIXO, SEM_NONO + SUFIXO)) {
			for (String hash : List.of(HashDaSupressao.valorAntigo(jidGravado), supressao.valorParaGravar(tenant, jidGravado))) {
				semearAg("DELETE FROM contato_sem_retomada");
				marcar(numA, hash);
				for (String contato : formas()) {
					assertThat(elegibilidade.motivoDoContato(numA, contato)).as("hash de %s, contato %s", jidGravado, contato)
							.isEqualTo(Optional.of(ElegibilidadeDoContato.SEM_INTERESSE));
				}
			}
		}
	}

	@Test
	void qa_ag5_achado5_outro_telefone_outro_numero_e_nao_celular_nao_casam() {
		marcar(numA, COM_NONO + SUFIXO);
		marcar(numB, "5542999990009" + SUFIXO);
		assertThat(elegibilidade.motivoDoContato(numA, "5542999990002")).isEmpty();
		assertThat(elegibilidade.motivoDoContato(numA, "554299990002@s.whatsapp.net")).isEmpty();
		assertThat(elegibilidade.motivoDoContato(numA, "5543999990001")).as("outro DDD").isEmpty();
		assertThat(elegibilidade.motivoDoContato(numA, "5542999990001999")).as("prefixo não casa").isEmpty();
		assertThat(elegibilidade.motivoDoContato(numA, "")).isEmpty();
		assertThat(elegibilidade.motivoDoContato(numA, "5542999990001%")).as("curinga de LIKE não casa").isEmpty();
		assertThat(elegibilidade.motivoDoContato(numA, "55429999900_1")).isEmpty();
		assertThat(elegibilidade.motivoDoContato(numA, "5542999990001'; DROP TABLE contato_sem_retomada; --")).isEmpty();
		assertThat(elegibilidade.motivoDoContato(numA, "5542999990009")).as("a marca do número B não vale no A").isEmpty();
		assertThat(elegibilidade.motivoDoContato(numB, COM_NONO)).as("a marca do A não vale no B").isEmpty();
		assertThat(elegibilidade.motivoDoContato(numB, "5542999990009")).isPresent();
	}

	@Test
	void qa_ag5_achado5_o_laco_pula_o_compromisso_so_com_telefone_cujo_sem_interesse_foi_gravado_sem_o_nono_digito() {
		marcar(numA, SEM_NONO + SUFIXO);
		long c = compromisso("Ivo", COM_NONO, null, sexta(10, 0), "marcado");
		for (int i = 0; i < 3; i++) {
			passarEVoltar(200);
		}
		assertThat(estadoDoEnvio(c, "confirmacao")).isEqualTo("pulada");
		assertThat(motivoDoEnvio(c, "confirmacao")).isEqualTo("sem_interesse");
		assertThat(envios()).isEmpty();
		assertThat(totalDeConversas()).as("nenhuma conversa criada para quem não quer receber").isZero();
	}

	@Test
	void qa_ag5_achado5_a_chave_do_java_e_a_mesma_do_sql() {
		var entradas = List.of(COM_NONO + SUFIXO, COM_NONO, SEM_NONO, "5511912345678", "551133334444", "5531999999999" + SUFIXO, "123456789012345@lid", "", "x",
				COM_NONO + "1",
				"+" + COM_NONO, COM_NONO + " ", "5542999990001@s.whatsapp.net@s.whatsapp.net", "5542999990001@S.WHATSAPP.NET", "5642999990001", "55429999900",
				"ñ" + COM_NONO);
		for (String entrada : entradas) {
			String doSql = jdbc.sql("SELECT " + ContatosIgnorados.chaveSql("?::text")).param(entrada).query(String.class).single();
			assertThat(ElegibilidadeDoContato.chave(entrada)).as("chave de [%s]", entrada.replace("\n", "\\n")).isEqualTo(doSql);
		}
	}

	@Test
	void qa_ag5_achado5_a_chave_do_java_com_quebra_de_linha_no_fim_e_a_mesma_do_sql() {
		String entrada = COM_NONO + "\n";
		String doSql = jdbc.sql("SELECT " + ContatosIgnorados.chaveSql("?::text")).param(entrada).query(String.class).single();
		assertThat(ElegibilidadeDoContato.chave(entrada)).as("o $ do Java casa antes do fim de linha final; o do SQL não").isEqualTo(doSql);
	}
}
