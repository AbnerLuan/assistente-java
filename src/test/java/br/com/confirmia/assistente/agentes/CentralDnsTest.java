package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import br.com.confirmia.assistente.central.CentralFalsa;
import br.com.confirmia.assistente.base.teste.ConfigDoResolvedor;
import br.com.confirmia.assistente.base.teste.ResolvedorPorTabela;

/**
 * CA11a.5 (D4): "nome que não resolve" sem consultar DNS nenhum: o resolvedor do cliente é o {@code ResolvedorDeNomes} do contexto,
 * aqui o {@link ResolvedorPorTabela}, sem entrada para {@code localhost}. O texto é o de central.py:266, em escrita e em
 * leitura, e o aviso é o de ConnectError. TRAVA ABSOLUTA: o host é o {@code localhost} (o profile de teste só aceita loopback) e
 * o teste confere que toda consulta ao resolvedor foi por ele (um nome sem entrada na tabela resolveria para um IP público).
 */
@Import(ConfigDoResolvedor.class)
@Timeout(180)
class CentralDnsTest extends BaseDaCentral {

	@Autowired
	private ResolvedorPorTabela dns;

	@DynamicPropertySource
	static void nomeSemDns(DynamicPropertyRegistry registro) {
		sobrescreverUrlDaCentral("http://localhost:" + CentralFalsa.compartilhada().porta());
	}

	@BeforeEach
	void tabelaSemLocalhost() {
		dns.zerar();
		dns.naoResolve("localhost");
	}

	@AfterEach
	void soLocalhost() {
		assertThat(dns.chamadas().stream().map(ResolvedorPorTabela.Chamada::host)).as("so o localhost (ou literal 127.0.0.1) foi resolvido")
				.isSubsetOf("localhost", "127.0.0.1");
	}

	private List<String> avisos() {
		return log.linhas().stream().filter(l -> l.startsWith("WARNING Central ")).toList();
	}

	@Test
	void ca11a_5_nome_que_nao_resolve_em_escrita_diz_que_nada_foi_enviado_e_nao_e_incerto() {
		Exception e = falha("central_lancar", args("central_lancar"));
		assertThat(ehIncerto(e)).isFalse();
		assertThat(e.getMessage()).isEqualTo(CentralForaDoArTest.NAO_CONECTOU);
		assertThat(avisos()).containsExactly("WARNING Central POST /lancamentos: falha de conexão (ConnectError)");
		assertThat(dns.chamadas()).isNotEmpty();
		semPedidos();
	}

	@Test
	void ca11a_5_nome_que_nao_resolve_em_leitura_tem_o_mesmo_texto() {
		Exception e = falha("central_catalogo", entrada());
		assertThat(e.getMessage()).isEqualTo(CentralForaDoArTest.NAO_CONECTOU);
		assertThat(avisos()).containsExactly("WARNING Central GET /catalogo: falha de conexão (ConnectError)");
		semPedidos();
	}

	@Test
	void ca11a_5_se_o_nome_resolve_para_o_loopback_o_pedido_sai_normalmente() throws Exception {
		dns.mapear("localhost", "127.0.0.1");
		assertThat(exec("central_resumo")).isEqualTo("Resumo: saldo R$ 10,00");
		assertThat(central.pedidos()).hasSize(1);
		assertThat(dns.chamadas()).isNotEmpty();
	}
}
