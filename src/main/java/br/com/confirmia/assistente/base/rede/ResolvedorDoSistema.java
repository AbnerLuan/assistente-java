package br.com.confirmia.assistente.base.rede;

import java.net.InetAddress;
import java.util.Arrays;
import java.util.List;

import org.springframework.stereotype.Component;

/** O resolvedor de verdade: o do sistema operacional. IP literal não consulta DNS. O prazo de 5 s é da {@link RedeSegura}. */
@Component
public class ResolvedorDoSistema implements ResolvedorDeNomes {

	@Override
	public List<String> resolver(String host, int porta) throws Exception {
		return Arrays.stream(InetAddress.getAllByName(host)).map(InetAddress::getHostAddress).distinct().toList();
	}
}
