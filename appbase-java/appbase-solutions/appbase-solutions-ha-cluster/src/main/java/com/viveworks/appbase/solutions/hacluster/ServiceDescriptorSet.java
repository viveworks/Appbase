/*
 * Copyright 2019 The original author or authors of Appbase
 *
 * This project includes software developed by the author or authors of
 * Appbase (https://github.com/viveworks/Appbase).
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.viveworks.appbase.solutions.hacluster;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** An ordered, consumer-replaceable bundle of {@link ServiceDescriptor}s that must resolve to a
 * unique, acyclic, fully-referenced dependency graph before a {@link ClusterPolicy} is ever
 * evaluated against it.
 * @author Navaneeth Mysore G
 * @param services the services in this set, in caller-declared order
 */
public record ServiceDescriptorSet(List<ServiceDescriptor> services) {

    public ServiceDescriptorSet {
        services = List.copyOf(Objects.requireNonNull(services, "services"));
    }

    /** @return the first service name that appears more than once, if any */
    public java.util.Optional<String> firstDuplicateName() {
        final Set<String> seen = new HashSet<>();
        for (final ServiceDescriptor service : services) {
            if (!seen.add(service.name())) {
                return java.util.Optional.of(service.name());
            }
        }
        return java.util.Optional.empty();
    }

    /** @return a dependency reference that names a service absent from this set, if any */
    public java.util.Optional<String> firstUnknownDependency() {
        final Set<String> names = names();
        for (final ServiceDescriptor service : services) {
            for (final String dependency : service.dependsOn()) {
                if (!names.contains(dependency)) {
                    return java.util.Optional.of(dependency);
                }
            }
        }
        return java.util.Optional.empty();
    }

    /** @return one service name on a dependency cycle, if the dependency graph is cyclic */
    public java.util.Optional<String> firstCycleMember() {
        final Map<String, ServiceDescriptor> byName = new HashMap<>();
        for (final ServiceDescriptor service : services) {
            byName.put(service.name(), service);
        }
        final Set<String> visited = new HashSet<>();
        final Set<String> onStack = new HashSet<>();
        for (final ServiceDescriptor service : services) {
            final java.util.Optional<String> cycle = detectCycle(service.name(), byName, visited, onStack, new ArrayDeque<>());
            if (cycle.isPresent()) {
                return cycle;
            }
        }
        return java.util.Optional.empty();
    }

    private static java.util.Optional<String> detectCycle(
            final String current,
            final Map<String, ServiceDescriptor> byName,
            final Set<String> visited,
            final Set<String> onStack,
            final Deque<String> path)
    {
        if (onStack.contains(current)) {
            return java.util.Optional.of(current);
        }
        if (!visited.add(current)) {
            return java.util.Optional.empty();
        }
        onStack.add(current);
        path.push(current);
        final ServiceDescriptor service = byName.get(current);
        if (service != null) {
            for (final String dependency : service.dependsOn()) {
                final java.util.Optional<String> found = detectCycle(dependency, byName, visited, onStack, path);
                if (found.isPresent()) {
                    return found;
                }
            }
        }
        path.pop();
        onStack.remove(current);
        return java.util.Optional.empty();
    }

    private Set<String> names() {
        final Set<String> names = new HashSet<>();
        for (final ServiceDescriptor service : services) {
            names.add(service.name());
        }
        return names;
    }
}
